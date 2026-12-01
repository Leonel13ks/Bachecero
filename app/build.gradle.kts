import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

// Credenciales del backend (Supabase: Postgres SQL + Storage bucket).
// Se leen de local.properties para no subirlas al repositorio:
//   supabase.url=https://xxxx.supabase.co
//   supabase.anonKey=eyJhbGciOi...
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun localProp(key: String): String = localProps.getProperty(key, "")

android {
    namespace = "com.example.bachecero"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.proyecto01.bachecero"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SUPABASE_URL", "\"${localProp("supabase.url")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${localProp("supabase.anonKey")}\"")
        buildConfigField("String", "SUPABASE_BUCKET", "\"${localProps.getProperty("supabase.bucket", "fotos-baches")}\"")
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        release {
            // Paso 2: R8 (AGP 9). `optimization.enable` equivale a minifyEnabled + shrinkResources.
            // Sin `packageScope` se usa "**": se reduce y ofusca TODO, incluido el código de la app.
            // Reglas propias en src/main/keepRules/rules.keep (sustituye a proguard-rules.pro).
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // 4.1 Local Storage
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)

    // 4.2 Cloud backend (REST de Supabase) + 4.2.3 Sync
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime.ktx)

    // Caché de imágenes, ubicación y mapa (OpenStreetMap, sin API key)
    implementation(libs.coil)
    implementation(libs.play.services.location)
    implementation(libs.osmdroid)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
