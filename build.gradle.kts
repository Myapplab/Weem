import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Modül bağımlılıkları ve yön denetimi: gradle/module-graph.properties (logic/ ile aynı kaynak).
apply(from = "gradle/module-graph.gradle.kts")


// S47-A1: Robolectric'in android-all jar'ı testin içinde Maven'dan çekilince CI zaman zaman "Failed to fetch maven artifact
// org.robolectric:android-all-instrumented" ile düşüyordu. Jar'ı Gradle çözer (yeniden deneme + Gradle önbelleği) ve
// build/robolectric-deps'e koyar; testler çevrimdışı dizinden okur. Sürüm: Robolectric 4.14.1 + @Config(sdk = [34]) =
// SDK 34 → "14-robolectric-10818077-i7" (DefaultSdkProvider; Robolectric ya da sdk değişirse burası da değişir).
val robolectricAndroidAll by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    add("robolectricAndroidAll", "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    // @Config(sdk) vermeyen testler (:map) varsayılan en yüksek SDK'yı ister: Robolectric 4.14.1 → SDK 35.
    add("robolectricAndroidAll", "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
val prepareRobolectricDeps = tasks.register<Sync>("prepareRobolectricDeps") {
    from(robolectricAndroidAll)
    into(layout.buildDirectory.dir("robolectric-deps"))
}
val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")

subprojects {
    // S40: CI günlüğünde başarısız testin tam yığını (rapor yüklenmiyor; kısa özet nedeni göstermiyordu).
    tasks.withType<Test>().configureEach {
        testLogging {
            events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
    // Robolectric kullanan modüller (:app, :map): android-all jar'ı çevrimdışı dizinden.
    if (project.name == "app" || project.name == "map") {
        tasks.withType<Test>().configureEach {
            dependsOn(prepareRobolectricDeps)
            systemProperty("robolectric.offline", "true")
            systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.absolutePath)
        }
    }
    // Ortak Android ayarları (Rawstats ile aynı: compile/target 36, min 29, Java/JVM 17).
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            namespace = "com.kuryelog.app.${project.name}"
            compileSdk = 36
            defaultConfig {
                minSdk = 29
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
        }
        // İnce Android katmanı: kararı veren kod aynı adlı logic/ modülünde.
        dependencies.add("implementation", "com.kuryelog.logic:${project.name}")
    }
    // Lint hataları CI'yı kırar; uyarılar ve ayarlar kök lint.xml'de.
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            lint {
                abortOnError = true
                lintConfig = rootProject.file("lint.xml")
            }
        }
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.android") {
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension> {
            compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
        }
    }
}
