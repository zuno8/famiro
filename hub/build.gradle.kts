plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "famiro.hub"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.famiro.hub"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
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
}
