import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version is read from version.properties (gitignored, bumped by
// the release tooling) so release bumps don't dirty the tracked
// build.gradle.kts. See the project's build docs.
val versionProps = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}


apply(from = rootProject.file("../secrets.gradle"))

fun appSecret(property: String, extract: String): String =
    (extra["secretLiteral"] as groovy.lang.Closure<*>).call(property, extract) as String


android {
    namespace = "com.connor.health"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.connor.health"
        minSdk = 26
        targetSdk = 35
        versionCode = (versionProps.getProperty("versionCode") ?: "1").toInt()
        versionName = versionProps.getProperty("versionName") ?: "1.0"
        vectorDrawables { useSupportLibrary = true }

        // CouchDB (couch.example.com) — same credentials as movie_player/notes.
        // Used for both the food library (lists-food_library) and the daily
        // consumption log (lists-food_log).
        buildConfigField(
            "String",
            "COUCH_URL",
            "\"https://couch.example.com\""
        )
        buildConfigField("String", "COUCH_USER", "\"user\"")
        buildConfigField(
            "String",
            "COUCH_PASSWORD",
            appSecret("couchPassword", """["app"]["token"]""")
        )

        // Agent-messenger backend (agents.example.com) for chatting with
        // the assistant. Shared personal-infra API key (api/serverKey).
        buildConfigField(
            "String",
            "AGENT_URL",
            "\"https://agents.example.com\""
        )
        buildConfigField(
            "String",
            "AGENT_API_KEY",
            appSecret("apiServerKey", """["api"]["serverKey"]""")
        )
        buildConfigField("String", "AGENT_NAME", "\"food-log\"")

        // Content hash of the app source, passed by scripts/android-release as
        // -Papp.sourceHash. Baked into the APK so the release script can verify
        // the built APK matches the source it was invoked against. Defaults to
        // "dev" for normal local builds.
        buildConfigField(
            "String",
            "SOURCE_HASH",
            "\"SRCHASH:" + providers.gradleProperty("app.sourceHash").getOrElse("dev") + "\""
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // HTTP client for direct CouchDB + the messaging REST API.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Markdown rendering for agent replies (Compose-native, Material 3),
    // same library as messenger.
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.27.0")

    // Wake-the-app ping when a generation settles (ntfy / other distributor).
    implementation("org.unifiedpush.android:connector:3.0.10")
}
