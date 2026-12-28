import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    // Всё приложение лежит в commonMain/commonTest.
    // Этот блок — конфигурация цели, а не платформенный код приложения.
    android {
        namespace = "ru.moneyaudit.shared"
        // Compose 1.13 требует compileSdk 37.1 (minCompileMinorSdk в AAR-метаданных).
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()

        // Хост-тесты (общие commonTest на JVM через Robolectric) в AGP 9 выключены по умолчанию.
        withHostTest {
            isIncludeAndroidResources = true
        }

        compilerOptions {
            jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvmTarget.get()))
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    compilerOptions {
        // Единственный expect/actual в проекте — логически пустой маркер тест-раннера.
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonMain.dependencies {
            // Compose Multiplatform 1.13: доступы вида `compose.runtime` удалены,
            // зависимости указываются напрямую.
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)

            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)

            // Моки вместо сервера: MockEngine — часть приложения (демо-режим), а не только тестов.
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.mock)

            implementation(libs.koin.core)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.turbine)
            implementation(libs.ktor.client.mock)
            implementation(libs.koin.test)
            implementation(libs.compose.uiTest)
        }

        // Robolectric нужен только чтобы одни и те же common-тесты
        // прогонялись как Android host tests (testAndroidHostTest).
        getByName("androidHostTest").dependencies {
            implementation(libs.robolectric)
            implementation(libs.androidx.compose.uiTestManifest)
        }
    }
}

// Robolectric гоняет sandbox на SDK 37 (compileSdk), а SDK 37 требует Java 21.
// Gradle-деемон уже на 21, но тестовые воркеры AGP по умолчанию берут 17 — поднимаем их до 21.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    val toolchains = project.extensions.getByType<JavaToolchainService>()
    javaLauncher.set(toolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    })
}
