plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.nolwidget"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.nolwidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "1.6"
    }
    // Optional private key (not in Git), so rebuilt APKs install over earlier ones.
    // Without it, Gradle uses this computer's own debug key.
    file("debug.keystore").takeIf { it.exists() }?.let { signingConfigs.getByName("debug").storeFile = it }
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
}
