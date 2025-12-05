import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile


plugins {
    java
    // Применяем плагин для Kotlin/JVM
    kotlin("jvm") version "2.1.0"
    // Применяем плагин для создания исполняемого JAR
    application
}

group = "org.taxdome"
version = "1.0-SNAPSHOT"
description = ""

val jacksonVersion: String by project


// Настраиваем целевую версию Java
java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
}

// Проверка версии Java, на которой запущен Gradle
val allowedJavaVersions = setOf("17", "20", "21", "22", "23", "24", "25")
val currentJavaVersion: String? = System.getProperty("java.specification.version")

if (currentJavaVersion !in allowedJavaVersions) {
    throw GradleException("Ошибка: Сборка запущена на Java $currentJavaVersion. Требуется одна из версий: $allowedJavaVersions")
}

buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.1.0")
    }
}

dependencies {
    // Kotlin Standard Library
    implementation(kotlin("stdlib"))

    // Jackson для парсинга JSON (быстрый и надежный)
    implementation("com.fasterxml.jackson.core:jackson-databind:${jacksonVersion}")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:${jacksonVersion}") // Поддержка java.time
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:${jacksonVersion}") // Поддержка Kotlin

    // Тестирование
    testImplementation("org.junit.jupiter:junit-jupiter-api:6.0.1")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:6.0.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.0")
}


// Настройка для Kotlin
tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

// Настройка для запуска приложения
application {
    mainClass.set("org.taxdome.Main")
}

tasks.test {
    useJUnitPlatform()
}

// Задача для создания исполняемого JAR (с зависимостями)
tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    manifest {
        attributes["Main-Class"] = application.mainClass.get()
        attributes["Implementation-Title"] = "Fund Load Restrictions Processor"
        attributes["Implementation-Version"] = archiveVersion.getOrElse("1.0-SNAPSHOT")
    }
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
}

