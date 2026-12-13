import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Firebase (notificações push): só com o app/google-services.json (do teu projeto Firebase).
// Sem ele a app compila e funciona na mesma, apenas sem push.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

// Chaves do Supabase: lidas do local.properties (no teu PC) ou de variáveis de ambiente (GitHub Actions).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(name: String): String = (localProps.getProperty(name) ?: System.getenv(name) ?: "").trim()

// Chave de assinatura de release (a MESMA em todas as versões, senão o Android não atualiza por cima).
// No teu PC: local.properties; no GitHub: secrets (ver .github/workflows/publicar-versao.yml).
val releaseStore = secret("RELEASE_STORE_FILE").takeIf { it.isNotEmpty() && rootProject.file(it).exists() }

android {
    namespace = "pt.carril.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "pt.carril.app"
        minSdk = 26
        targetSdk = 36
        // Versão da app: versionCode tem de subir a cada publicação (1, 2, 3…);
        // versionName é o texto que aparece em "Mais" e em "Sobre".
        versionCode = 27
        versionName = "1.15"

        buildConfigField("String", "SUPABASE_URL", "\"${secret("SUPABASE_URL")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${secret("SUPABASE_ANON_KEY")}\"")
    }

    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = rootProject.file(releaseStore)
            storePassword = secret("RELEASE_STORE_PASSWORD")
            keyAlias = secret("RELEASE_KEY_ALIAS")
            keyPassword = secret("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Com a chave de release configurada, assina com ela; sem ela, com a de debug (só para testar).
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Bibliotecas nativas não comprimidas e alinhadas a 16 KB (por defeito no AGP 8.5.1+).
        jniLibs.useLegacyPackaging = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime)
    // 16 KB: substitui a versão antiga trazida pelo Compose.
    implementation(libs.androidx.graphics.path)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.maplibre)

    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(libs.junit)
}
