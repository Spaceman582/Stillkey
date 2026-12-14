plugins { id("com.android.application") version "9.3.1" }

android {
    namespace = "io.stillkey"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.stillkey"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes { debug { applicationIdSuffix = ".debug" } }
}

dependencies {
    implementation("com.lambdapioneer.argon2kt:argon2kt:1.6.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("app.keemobile:kotpass:0.13.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.apache.commons:commons-csv:1.10.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}


android.sourceSets["androidTest"].assets.srcDir("build/interop")
