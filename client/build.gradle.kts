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
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.code.scanner)
}
