import com.android.build.api.variant.FilterConfiguration.FilterType.ABI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val apkVersion = Properties().apply {
    rootProject.file("apk-version.properties").inputStream().use { load(it) }
}

android {
    namespace = "com.littlelaunchpad.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.littlelaunchpad.app"
        minSdk = 26
        targetSdk = 37
        versionCode = (providers.gradleProperty("apkVersionCode").orNull ?: apkVersion.getProperty("apkVersionCode")).toInt()
        versionName = providers.gradleProperty("apkVersionName").orNull ?: apkVersion.getProperty("apkVersionName")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
        }
    }

    packaging {
        // Compress LibVLC in the APK. Android extracts the matching libraries on install.
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += setOf("lib/x86/**", "lib/x86_64/**")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val arm64 = variant.outputs.find { output ->
            output.filters.any { it.filterType == ABI && it.identifier == "arm64-v8a" }
        }
        arm64?.outputFileName?.set("app-debug.apk")
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.libvlc.all)
    implementation(libs.material)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
