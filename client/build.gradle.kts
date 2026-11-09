plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "famiro.client"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.famiro"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    signingConfigs {
        create("release") {
            storeFile = providers.gradleProperty("famiro.client.storeFile").orNull?.let(::file)
            storePassword = providers.gradleProperty("famiro.client.password").orNull
            keyAlias = "famiro-upload"
            keyPassword = storePassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    flavorDimensions += "env"
    productFlavors {
        create("staging") {
            dimension = "env"
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"sugu-staging\"")
            buildConfigField("String", "FIREBASE_APP_ID", "\"REMOVED\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"REMOVED\"")
            buildConfigField("String", "FIRESTORE_DATABASE", "\"famiro\"")
        }
        create("prod") {
            dimension = "env"
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"sugu-famiro-prod\"")
            buildConfigField("String", "FIREBASE_APP_ID", "\"REMOVED\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"REMOVED\"")
            buildConfigField("String", "FIRESTORE_DATABASE", "\"(default)\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(project(":ui"))
    implementation(libs.code.scanner)
}
