plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.eduferro26.hrv"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.eduferro26.hrv"
        minSdk = 26
        targetSdk = 35
        // Cada compilación de GitHub sube el número, así se instala encima de la anterior.
        val ciBuild = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = 1 + ciBuild
        versionName = if (ciBuild > 0) "0.1.0-b$ciBuild" else "0.1.0"
    }

    signingConfigs {
        // Clave fija y pública a propósito: solo sirve para que todas las versiones lleven la
        // misma firma y el Karoo las acepte como actualización.
        create("sideload") {
            storeFile = file("sideload.keystore")
            storePassword = "karoohrv"
            keyAlias = "sideload"
            keyPassword = "karoohrv"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sideload")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        // La pantalla de ajustes usa Compose, como en karoo-tempoguard.
        // El campo de datos no: son textos de Android.
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric baja Android por su cuenta; Maven Central a veces lo rechaza por saturación.
        unitTests.all {
            it.systemProperty(
                "robolectric.dependency.repo.url",
                "https://maven-central.storage-download.googleapis.com/maven2",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
    }
}

dependencies {
    implementation("io.hammerhead:karoo-ext:1.1.9")
    // Pantalla de ajustes, mismas versiones que karoo-tempoguard.
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui:1.12.1")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
