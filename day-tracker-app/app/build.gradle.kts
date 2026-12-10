plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.rasooli.daytracker"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.rasooli.daytracker"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }

    signingConfigs {
        create("release") {
            val ks = project.findProperty("ksFile") as String?
            if (ks != null) {
                storeFile = file(ks)
                storePassword = project.findProperty("ksPass") as String
                keyAlias = "daytracker"
                keyPassword = project.findProperty("ksPass") as String
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (project.hasProperty("ksFile")) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
