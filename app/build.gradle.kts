plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val build = (System.getenv("BUILD_NUMBER") ?: "1").toInt()

android {
    namespace = "com.marco90.mlpool"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.marco90.mlpool"
        minSdk = 26
        targetSdk = 35
        versionCode = build
        versionName = "0.1.$build"
    }
    // Chiave di prova condivisa: serve solo ad aggiornare l'app senza disinstallarla.
    signingConfigs {
        create("test") {
            storeFile = file("test.keystore")
            storePassword = "android"
            keyAlias = "test"
            keyPassword = "android"
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("test") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.testLogging {
                    events("passed", "failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                }
                // librerie dei test: mirror di Google, perché Maven Central limita le build su GitHub
                it.systemProperty("robolectric.dependency.repo.id", "google-mirror")
                it.systemProperty("robolectric.dependency.repo.url", System.getenv("TEST_REPO") ?: "https://maven-central.storage-download.googleapis.com/maven2")
            }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
