plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

// Reuse the launcher icons and logo from the main app instead of duplicating them.
val appRes = rootProject.layout.projectDirectory.dir("app/src/main/res")
val appIcons = tasks.register<Sync>("syncAppIcons") {
    from(appRes) {
        include("mipmap-*/ic_launcher.png")
        include("mipmap-anydpi-v26/ic_launcher.xml")
        include("drawable/ic_launcher_foreground.xml")
        include("drawable/ic_launcher_foreground_monochrome.xml")
        include("drawable/ic_logo.xml")
    }
    into(layout.buildDirectory.dir("generated/appIcons/res"))
}

android {
    namespace = "app.comaps.wear"
    compileSdk = providers.gradleProperty("propCompileSdkVersion").get().toInt()

    defaultConfig {
        applicationId = "app.comaps.wear"
        minSdk = 30
        targetSdk = providers.gradleProperty("propTargetSdkVersion").get().toInt()
        versionCode = rootProject.ext.get("versionCode") as Int
        versionName = rootProject.ext.get("versionName") as String
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    sourceSets {
        getByName("main").res.srcDir(layout.buildDirectory.dir("generated/appIcons/res"))
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.wear.compose.material)
    implementation(libs.androidx.wear.compose.foundation)
}

tasks.named("preBuild") { dependsOn(appIcons) }
