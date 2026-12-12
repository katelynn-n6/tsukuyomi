import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing: loads from ~/Documents/keys/tsukuyomi.properties when
// present (local + CI both write there), otherwise the release build is
// simply unsigned, so source builds never require the private key.
val releaseKeystore = System.getProperty("user.home")?.let { home ->
    Properties().apply {
        val f = file("$home/Documents/keys/tsukuyomi.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = !releaseKeystore?.getProperty("storeFile").isNullOrBlank()
// Local-only: the AI explain Worker URL. Blank in CI/source builds.
val explainUrl = releaseKeystore?.getProperty("aiEndpoint") ?: ""

android {
    namespace = "com.example.tsukuyomi"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.tsukuyomi"
        minSdk = 24
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Local-only (~/Documents/keys/tsukuyomi.properties): the explain
        // Worker URL. Absent in CI/source builds, so public APKs ship blank.
        buildConfigField("String", "EXPLAIN_URL", "\"$explainUrl\"")
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(releaseKeystore!!.getProperty("storeFile"))
                storePassword = releaseKeystore.getProperty("storePassword")
                keyAlias = releaseKeystore.getProperty("keyAlias")
                keyPassword = releaseKeystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            // R8 full mode crashes at launch (IllegalAccessError against a
            // kotlin stdlib internal). Off until keep rules are sorted.
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            // Kuromoji's ipadic and core jars both ship these; drop duplicates.
            excludes += "/META-INF/{CONTRIBUTORS.md,LICENSE.md,LICENSE.txt,NOTICE.md}"
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}