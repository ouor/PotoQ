pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "potoq"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

// 모듈 목록 = ARCHITECTURE 3.1. 모듈을 늘리면 3.1 표와 build-logic ModuleRules 표를 함께 고친다(아키텍트 리뷰).
include(":app")
include(":benchmark")
include(":lint")

include(":feature:onboarding")
include(":feature:photos")
include(":feature:viewer")
include(":feature:search")
include(":feature:similar")
include(":feature:albums")
include(":feature:basket")
include(":feature:cleanup")
include(":feature:settings")

include(":core:navigation")
include(":core:designsystem")
include(":core:ui")
include(":core:model")
include(":core:domain")
include(":core:common")
include(":core:database")
include(":core:media")
include(":core:ml")
include(":core:index")
include(":core:analysis")
include(":core:download")
include(":core:settings")
include(":core:data")
include(":core:testing")

check(JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_21)) {
    "Potoq 빌드에는 JDK 21 이상이 필요합니다. 현재: ${JavaVersion.current()} (${System.getProperty("java.home")})"
}
