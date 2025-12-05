// Подавляем предупреждение о @Incubating API, так как это стандартный способ в Gradle 7/8
@file:Suppress("UnstableApiUsage")

pluginManagement {
    repositories {
        // Репозиторий для официальных плагинов Gradle
        gradlePluginPortal()
        // Maven Central часто нужен для транзитивных зависимостей плагинов
        mavenCentral()
    }
}

// Имя вашего корневого проекта
rootProject.name = "FundLoad"

// Централизованное управление репозиториями
dependencyResolutionManagement {
    // FAIL_ON_PROJECT_REPOS заставляет Gradle падать, если в build.gradle.kts
    // кто-то попытается добавить repositories {} вручную (хорошая практика для строгости)
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}
