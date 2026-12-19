// Kharcha 5: new screens (Kotlin + Compose) on top of the money rules, storage and sync from ../android,
// which stay the single copy (fin_plan.py's twin is still ../android/src/app/fin/sms/Plan.java).
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val engine = listOf("Store", "Api", "Local", "Ledger", "Wealth", "Plan", "SmsParse", "BankFilter", "Backup",
    "SyncJob", "ShareActivity", "Reminders")

android {
    namespace = "app.fin.sms"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.fin.sms"
        minSdk = 29
        targetSdk = 36
        versionCode = 16
        versionName = "5.4"
    }
    signingConfigs {
        create("fin") {
            storeFile = file("../../android/signing/fin.keystore")
            storePassword = file("../../android/signing/password.txt").readText().trim()
            keyAlias = "fin"
            keyPassword = storePassword
        }
    }
    buildTypes {
        // preview: installs beside 4.5 as "Kharcha 5 preview", so trying it risks nothing
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".next"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fin")
            manifestPlaceholders["appName"] = "Kharcha 5 preview"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fin")
            manifestPlaceholders["appName"] = "Kharcha"
        }
        debug { manifestPlaceholders["appName"] = "Kharcha debug" }
    }
    sourceSets["main"].java.srcDir(layout.buildDirectory.dir("engine"))
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.biometric:biometric:1.1.0")
}

// the engine files, copied from the 4.5 project at build time so there's one copy to edit
val copyEngine = tasks.register<Sync>("copyEngine") {
    from("../../android/src") { engine.forEach { include("app/fin/sms/$it.java") } }
    into(layout.buildDirectory.dir("engine"))
}
tasks.named("preBuild") { dependsOn(copyEngine) }
