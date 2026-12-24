plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.diandu"
    androidResources.noCompress += "bin"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.diandu"
        minSdk = 26
        targetSdk = 35
        val version = providers.gradleProperty("releaseVersion").getOrElse("0.1.0")
        require(version.matches(Regex("""(0|[1-9][0-9]{0,3})(\.(0|[1-9][0-9]{0,2})){2}""")))
        val (major, minor, patch) = version.split('.').map(String::toInt)
        require(major <= 2099)
        versionCode = major * 1_000_000 + minor * 1_000 + patch + 1
        versionName = version
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
