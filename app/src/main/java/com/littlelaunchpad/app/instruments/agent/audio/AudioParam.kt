package com.littlelaunchpad.app.instruments.agent.audio

import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/**
 * An automatable value that follows the rules of Chromium's AudioParam timeline, so envelopes,
 * releases and bends land on the same samples as in the browser. That includes its quirks: a
 * cancel-and-hold with no later event does nothing, a ramp with no earlier event starts from the
 * current value at the next quantum, and events more than 1.5 quanta in the past are dropped.
 *
 * Call [process] once per quantum before reading [values]. Render thread only.
 */
internal class AudioParam(private val context: RenderContext, defaultValue: Float) {

    private class Event(
        val type: Int,
        var time: Double,
        var value: Float,
        val timeConstant: Double = 0.0,
        /** For ramps: the param's value when the ramp was requested. */
        val initialValue: Float = 0f,
        /** For cancel-and-hold: the ramp that was cut short. */
        val saved: Event? = null,
        var hasCancelledValue: Boolean = false,
    )

    private val events = ArrayList<Event>(8)
    private val newEvents = ArrayList<Event>(4)

    /** The value the param holds when no automation is running: the last computed value. */
    var intrinsicValue: Float = defaultValue
        private set

    /** This quantum's values, valid after [process]. */
    val values = FloatArray(QUANTUM)

    /** Whether this quantum was computed per sample, as Chromium's a-rate path does. */
    var sampleAccurate = false
        private set

    /** Whether every entry of [values] is the same this quantum. */
    var isConstant = true
        private set

    /** An audio-rate signal summed into the values, like a node connected to the param. */
    var modulation: FloatArray? = null

    /** Like assigning `param.value`: sets the value now and schedules it at the current time. */
    fun setValue(value: Float) {
        intrinsicValue = value
        setValueAtTime(value, context.time)
    }

    fun setValueAtTime(value: Float, time: Double) = insert(Event(SET_VALUE, time, value))

    fun linearRampToValueAtTime(value: Float, time: Double) =
        insert(Event(LINEAR_RAMP, time, value, initialValue = intrinsicValue))

    fun exponentialRampToValueAtTime(value: Float, time: Double) =
        insert(Event(EXPONENTIAL_RAMP, time, value, initialValue = intrinsicValue))

    fun setTargetAtTime(target: Float, time: Double, timeConstant: Double) =
        insert(Event(SET_TARGET, time, target, timeConstant))

    fun cancelAndHoldAtTime(cancelTime: Double) {
        var index = events.indexOfFirst { it.time > cancelTime }.let { if (it < 0) events.size else it }
        val before = events.getOrNull(index - 1)
        if (before != null && before.type == SET_TARGET) {
            index -= 1
        } else if (index == events.size) {
            return // Nothing after the cancel time: Chromium leaves the timeline as it is.
        }
        val cancelled = events[index]
        var hold: Event? = null
        when (cancelled.type) {
            LINEAR_RAMP, EXPONENTIAL_RAMP -> hold = Event(CANCEL, cancelTime, 0f, saved = cancelled)
            SET_TARGET -> if (cancelled.time < cancelTime) {
                index += 1
                hold = Event(CANCEL, cancelTime, 0f)
            }
        }
        while (events.size > index) newEvents.remove(events.removeAt(events.size - 1))
        if (hold != null) insert(hold)
    }

    /**
     * Holds the value at [time], so that a ramp scheduled next starts there and then. This is the
     * usual Web Audio idiom of `cancelAndHoldAtTime(t)` followed by `setValueAtTime(value, t)`.
     * Plain [cancelAndHoldAtTime] does nothing once every event lies before [time], and a ramp
     * scheduled after it starts from that last event instead. Meant for the current time.
     */
    fun holdAtTime(time: Double) {
        val last = events.lastOrNull()
        when {
            last != null && (last.time > time || last.type == SET_TARGET) -> cancelAndHoldAtTime(time)
            last != null && last.type != CANCEL -> setValueAtTime(last.value, time)
            else -> setValueAtTime(intrinsicValue, time)
        }
    }

    private fun insert(event: Event) {
        if (events.isEmpty() && (event.type == LINEAR_RAMP || event.type == EXPONENTIAL_RAMP)) {
            // A ramp needs a starting point; it is moved to the current time at the next quantum.
            val start = Event(SET_VALUE, 0.0, event.initialValue)
            events.add(start)
            newEvents.add(start)
        }
        var i = 0
        while (i < events.size) {
            val existing = events[i]
            if (existing.time == event.time && existing.type == event.type) {
                newEvents.remove(existing)
                events[i] = event
                newEvents.add(event)
                return
            }
            if (existing.time > event.time) break
            i++
        }
        events.add(i, event)
        newEvents.add(event)
    }

    /** Computes [values] for the quantum starting at the context's current frame. */
    fun process() {
        val start = context.frame
        sampleAccurate = hasValues(start)
        if (sampleAccurate) {
            intrinsicValue = timeline(start, start + QUANTUM, intrinsicValue, context.sampleRateD)
        } else {
            values.fill(intrinsicValue)
        }
        val mod = modulation
        if (mod != null) {
            sampleAccurate = true
            for (i in 0 until QUANTUM) values[i] += mod[i]
        }
        isConstant = !sampleAccurate || allEqual(values)
    }

    private fun hasValues(currentFrame: Long): Boolean {
        if (events.isEmpty()) return false
        if (events.size == 1 && events[0].type == SET_VALUE) {
            val eventFrame = (events[0].time * context.sampleRateD).toLong()
            return eventFrame <= currentFrame + QUANTUM
        }
        return true
    }

    /** Chromium's ValuesForFrameRangeImpl for the event types the instruments use. */
    private fun timeline(startFrame: Long, endFrame: Long, defaultValue: Float, sampleRate: Double): Float {
        val out = values
        val n = QUANTUM
        if (events.isEmpty() || endFrame / sampleRate <= events[0].time) {
            out.fill(defaultValue)
            return defaultValue
        }
        if (newEvents.isNotEmpty()) clampNewEvents(startFrame / sampleRate)
        if (allEventsInThePast(startFrame / sampleRate, sampleRate)) {
            out.fill(defaultValue)
            return defaultValue
        }

        var currentFrame = startFrame
        var writeIndex = 0
        val firstTime = events[0].time
        if (firstTime > startFrame / sampleRate) {
            var fillToEnd = endFrame
            val firstFrame = ceil(firstTime * sampleRate)
            if (endFrame > firstFrame) fillToEnd = firstFrame.toLong()
            val fillTo = min((fillToEnd - startFrame).toInt(), n)
            out.fill(defaultValue, 0, fillTo)
            writeIndex = fillTo
            currentFrame += fillTo
        }

        var value = defaultValue
        var lastSkipped = 0
        val count = events.size
        var i = 0
        while (i < count && writeIndex < n) {
            val event = events[i]
            val next = if (i < count - 1) events[i + 1] else null
            if (!isEventCurrent(event, next, currentFrame, sampleRate)) {
                lastSkipped = i
                i++
                continue
            }
            val value1 = event.value
            val time1 = event.time
            var value2 = next?.value ?: value1
            var time2 = next?.time ?: (endFrame / sampleRate + 1)
            var nextType = next?.type ?: NONE

            val saved = next?.saved
            if (next != null && next.type == CANCEL && saved != null && event.type != SET_TARGET) {
                // A ramp cut short by cancel-and-hold: run it up to the cancel time.
                time2 = next.time
                nextType = saved.type
                if (next.hasCancelledValue) {
                    value2 = next.value
                } else {
                    value2 = if (saved.type == LINEAR_RAMP) {
                        linearAt(next.time, value1, time1, saved.value, saved.time).toFloat()
                    } else {
                        exponentialAt(next.time, value1, time1, saved.value, saved.time).toFloat()
                    }
                    next.value = value2
                    next.hasCancelledValue = true
                }
            }

            var fillToEndFrame = endFrame
            if (endFrame > time2 * sampleRate) fillToEndFrame = ceil(time2 * sampleRate).toLong()
            val fillToFrame = min((fillToEndFrame - startFrame).toInt(), n)

            when {
                nextType == LINEAR_RAMP -> {
                    val deltaTime = time2 - time1
                    val k = if (deltaTime > 0) (1 / deltaTime).toFloat() else 0f
                    val delta = value2 - value1
                    while (writeIndex < fillToFrame) {
                        val x = (currentFrame / sampleRate - time1).toFloat()
                        value = value1 + delta * x * k
                        out[writeIndex++] = value
                        currentFrame++
                    }
                }
                nextType == EXPONENTIAL_RAMP -> {
                    if (value1 * value2 <= 0 || time1 >= time2) {
                        value = value1
                        while (writeIndex < fillToFrame) out[writeIndex++] = value
                    } else {
                        val deltaTime = time2 - time1
                        val frames = deltaTime * sampleRate
                        val multiplier = (value2 / value1).toDouble().pow(1.0 / frames)
                        value = (value1 * (value2.toDouble() / value1).pow((currentFrame / sampleRate - time1) / deltaTime)).toFloat()
                        var accumulator = value.toDouble()
                        while (writeIndex < fillToFrame) {
                            out[writeIndex++] = accumulator.toFloat()
                            accumulator *= multiplier
                        }
                        if (writeIndex >= 1) value = out[writeIndex - 1]
                        currentFrame = fillToEndFrame
                    }
                }
                else -> when (event.type) {
                    SET_VALUE, LINEAR_RAMP -> {
                        currentFrame = fillToEndFrame
                        value = event.value
                        while (writeIndex < fillToFrame) out[writeIndex++] = value
                    }
                    EXPONENTIAL_RAMP -> {
                        currentFrame = fillToEndFrame
                        if (i >= 1 && events[i - 1].value * event.value > 0) value = event.value
                        while (writeIndex < fillToFrame) out[writeIndex++] = value
                    }
                    CANCEL -> {
                        if (event.hasCancelledValue) {
                            value = event.value
                        } else {
                            val cancelFrame = time1 * sampleRate
                            val previous = events.getOrNull(i - 1)
                            if (previous != null && previous.type == SET_TARGET &&
                                cancelFrame <= currentFrame && currentFrame < cancelFrame + 1
                            ) {
                                val discrete = discreteTimeConstant(previous.timeConstant, sampleRate)
                                value += (previous.value - value) * discrete
                            }
                        }
                        while (writeIndex < fillToFrame) out[writeIndex++] = value
                        currentFrame = fillToEndFrame
                    }
                    SET_TARGET -> {
                        val target = value1
                        val discrete = discreteTimeConstant(event.timeConstant, sampleRate)
                        val rampStartFrame = time1 * sampleRate
                        value = if (rampStartFrame <= currentFrame && currentFrame < rampStartFrame + 1) {
                            (target + (value - target) * exp(-(currentFrame / sampleRate - time1) / event.timeConstant)).toFloat()
                        } else {
                            value + (target - value) * discrete
                        }
                        if (hasConverged(value, target)) {
                            currentFrame += fillToFrame - writeIndex
                            while (writeIndex < fillToFrame) out[writeIndex++] = target
                            value = target
                        } else {
                            // Four steps at a time with expanded constants, as Chromium's x86
                            // build does; it settles closer to the target than one step at a time.
                            val c0 = discrete
                            val c1 = c0 * (2 - c0)
                            val c2 = c0 * ((c0 - 3) * c0 + 3)
                            val c3 = c0 * (c0 * ((4 - c0) * c0 - 6) + 4)
                            val fourEnd = writeIndex + (fillToFrame - writeIndex) / 4 * 4
                            while (writeIndex < fourEnd) {
                                val delta = target - value
                                out[writeIndex] = value
                                out[writeIndex + 1] = value + delta * c0
                                out[writeIndex + 2] = value + delta * c1
                                out[writeIndex + 3] = value + delta * c2
                                value += delta * c3
                                writeIndex += 4
                            }
                            while (writeIndex < fillToFrame) {
                                out[writeIndex++] = value
                                value += (target - value) * discrete
                            }
                            if (writeIndex >= 1) value = out[writeIndex - 1]
                            currentFrame = fillToEndFrame
                        }
                    }
                }
            }
            i++
        }
        if (lastSkipped > 0) repeat(min(lastSkipped - 1, events.size)) { events.removeAt(0) }
        while (writeIndex < n) out[writeIndex++] = value
        return out[n - 1]
    }

    private fun isEventCurrent(event: Event, next: Event?, currentFrame: Long, sampleRate: Double): Boolean {
        if (next != null && next.time < currentFrame / sampleRate) {
            // A SetValue that lands inside the previous frame still applies; anything else is over.
            val eventFrame = event.time * sampleRate
            return event.type == SET_VALUE && eventFrame <= currentFrame && currentFrame < eventFrame + 1
        }
        return true
    }

    private fun clampNewEvents(currentTime: Double) {
        var clamped = false
        for (event in newEvents) {
            if (event.time < currentTime) {
                event.time = currentTime
                clamped = true
            }
        }
        if (clamped) events.sortBy { it.time } // Stable, as Chromium's std::stable_sort.
        newEvents.clear()
    }

    /**
     * Once the last event is well in the past the value just holds. Chromium keeps that last
     * event, so a ramp requested later starts from it rather than from the current time: a live
     * release after a finished attack ramps from the attack's end and is heard as a sudden cut.
     */
    private fun allEventsInThePast(currentTime: Double, sampleRate: Double): Boolean {
        val last = events[events.size - 1]
        if (last.time + 1.5 * QUANTUM / sampleRate >= currentTime || last.type == SET_TARGET) return false
        while (events.size > 1) events.removeAt(0)
        return true
    }

    private companion object {
        const val SET_VALUE = 0
        const val LINEAR_RAMP = 1
        const val EXPONENTIAL_RAMP = 2
        const val SET_TARGET = 3
        const val CANCEL = 4
        const val NONE = 5

        const val SET_TARGET_THRESHOLD = 1.5e-6f
        const val SET_TARGET_ZERO_THRESHOLD = 1e-20f

        fun hasConverged(value: Float, target: Float) =
            abs(value - target) < SET_TARGET_THRESHOLD * abs(target) ||
                (target == 0f && abs(value) < SET_TARGET_ZERO_THRESHOLD)

        fun discreteTimeConstant(timeConstant: Double, sampleRate: Double): Float =
            (1 - exp(-1 / (sampleRate * timeConstant))).toFloat()

        fun linearAt(t: Double, v1: Float, t1: Double, v2: Float, t2: Double): Double =
            v1 + (v2 - v1) * (t - t1) / (t2 - t1)

        fun exponentialAt(t: Double, v1: Float, t1: Double, v2: Float, t2: Double): Double =
            v1 * (v2.toDouble() / v1).pow((t - t1) / (t2 - t1))

        fun allEqual(values: FloatArray): Boolean {
            val first = values[0]
            for (v in values) if (v != first) return false
            return true
        }
    }
}
