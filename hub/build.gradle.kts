plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun relay(name: String) = "\"${providers.gradleProperty("famiro.$name").getOrElse("")}\""

android {
    namespace = "famiro.hub"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.famiro.hub"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.2.0"
    }

    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
    }

    signingConfigs {
        create("release") {
            storeFile = providers.gradleProperty("famiro.hub.storeFile").orNull?.let(::file)
            storePassword = providers.gradleProperty("famiro.hub.password").orNull
            keyAlias = "famiro-hub"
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
            buildConfigField("String", "FIREBASE_PROJECT_ID", relay("staging.firebaseProjectId"))
            buildConfigField("String", "FIREBASE_APP_ID", relay("hub.staging.firebaseAppId"))
            buildConfigField("String", "FIREBASE_API_KEY", relay("staging.firebaseApiKey"))
            buildConfigField("String", "FIRESTORE_DATABASE", relay("staging.firestoreDatabase"))
            buildConfigField("String", "TURNSTILE_SITE_KEY", relay("staging.turnstileSiteKey"))
            buildConfigField("String", "API_URL", relay("staging.apiUrl"))
            buildConfigField("String", "UPDATE_URL", "\"\"")
        }
        create("prod") {
            dimension = "env"
            buildConfigField("String", "FIREBASE_PROJECT_ID", relay("prod.firebaseProjectId"))
            buildConfigField("String", "FIREBASE_APP_ID", relay("hub.prod.firebaseAppId"))
            buildConfigField("String", "FIREBASE_API_KEY", relay("prod.firebaseApiKey"))
            buildConfigField("String", "FIRESTORE_DATABASE", relay("prod.firestoreDatabase"))
            buildConfigField("String", "TURNSTILE_SITE_KEY", relay("prod.turnstileSiteKey"))
            buildConfigField("String", "API_URL", relay("prod.apiUrl"))
            buildConfigField("String", "UPDATE_URL", "\"https://api.github.com/repos/zuno8/famiro/releases/latest\"")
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
    implementation(project(":ui"))
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.zxing.core)
}
