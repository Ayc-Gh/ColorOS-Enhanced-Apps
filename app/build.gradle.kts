import java.util.Properties
plugins { id("com.android.application") }
// Optional local install of the same module, isolated from installed release data.
val nativePreview = providers.gradleProperty("nativePreview").orNull == "true"
val signingProperties = Properties().apply {
    val f=rootProject.file("keystore.properties")
    if(!nativePreview && f.exists()) f.inputStream().use { load(it) }
}
android {
    namespace = "io.github.oshin.windowcapture"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "ayc.x7ucoloros.expand"
        manifestPlaceholders["moduleLabel"] = if (nativePreview) "CTOOL · 原生版" else "@string/app_name"
        minSdk = 33; targetSdk = 37
        // Keep the upgrade sequence that predates CTOOL 1.0.0 (130202).
        versionCode = 130203; versionName = "1.1.0"
    }
    if(signingProperties.isNotEmpty()) signingConfigs.create("personal") {
        storeFile=rootProject.file(signingProperties.getProperty("storeFile"))
        storePassword=signingProperties.getProperty("storePassword")
        keyAlias=signingProperties.getProperty("keyAlias")
        keyPassword=signingProperties.getProperty("keyPassword")
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled=true; isShrinkResources=true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (nativePreview) {
                applicationIdSuffix = ".native"
                signingConfig = signingConfigs.getByName("debug")
            }
            else if(signingProperties.isNotEmpty()) signingConfig=signingConfigs.getByName("personal")
        }
    }
    compileOptions { sourceCompatibility=JavaVersion.VERSION_21; targetCompatibility=JavaVersion.VERSION_21 }
    buildFeatures { buildConfig=true }
}
dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
