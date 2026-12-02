import java.util.Properties
plugins { id("com.android.application") }
val signingProperties = Properties().apply {
    val f=rootProject.file("keystore.properties")
    if(f.exists()) f.inputStream().use { load(it) }
}
android {
    namespace = "io.github.oshin.windowcapture"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "ayc.x7ucoloros.expand"
        minSdk = 33; targetSdk = 37
        versionCode = 130002; versionName = "13.0.2"
        ndk { abiFilters += "arm64-v8a" }
    }
    if(signingProperties.isNotEmpty()) signingConfigs.create("personal") {
        storeFile=rootProject.file(signingProperties.getProperty("storeFile"))
        storePassword=signingProperties.getProperty("storePassword")
        keyAlias=signingProperties.getProperty("keyAlias")
        keyPassword=signingProperties.getProperty("keyPassword")
    }
    buildTypes { release {
        isMinifyEnabled=true; isShrinkResources=true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        if(signingProperties.isNotEmpty()) signingConfig=signingConfigs.getByName("personal")
    } }
    compileOptions { sourceCompatibility=JavaVersion.VERSION_21; targetCompatibility=JavaVersion.VERSION_21 }
    buildFeatures { buildConfig=true }
}
dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
