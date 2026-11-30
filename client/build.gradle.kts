plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun relay(name: String) = "\"${providers.gradleProperty("famiro.$name").getOrElse("")}\""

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
            buildConfigField("String", "FIREBASE_PROJECT_ID", relay("staging.firebaseProjectId"))
            buildConfigField("String", "FIREBASE_APP_ID", relay("client.staging.firebaseAppId"))
            buildConfigField("String", "FIREBASE_API_KEY", relay("staging.firebaseApiKey"))
            buildConfigField("String", "FIRESTORE_DATABASE", relay("staging.firestoreDatabase"))
            buildConfigField("String", "LICENSE_SERVER", relay("staging.licenseServer"))
            buildConfigField("String", "TURNSTILE_SITE_KEY", relay("staging.turnstileSiteKey"))
        }
        create("prod") {
            dimension = "env"
            buildConfigField("String", "FIREBASE_PROJECT_ID", relay("prod.firebaseProjectId"))
            buildConfigField("String", "FIREBASE_APP_ID", relay("client.prod.firebaseAppId"))
            buildConfigField("String", "FIREBASE_API_KEY", relay("prod.firebaseApiKey"))
            buildConfigField("String", "FIRESTORE_DATABASE", relay("prod.firestoreDatabase"))
            buildConfigField("String", "LICENSE_SERVER", relay("prod.licenseServer"))
            buildConfigField("String", "TURNSTILE_SITE_KEY", relay("prod.turnstileSiteKey"))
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

    testImplementation(kotlin("test-junit"))
}
