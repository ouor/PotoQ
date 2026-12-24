plugins {
    alias(libs.plugins.potoq.jvm.library)
    alias(libs.plugins.potoq.hilt)
}

// 코어↔UI 경계(ARCHITECTURE 5장). 순수 Kotlin: PagingData 는 paging-common(JVM) 의 것을 쓴다.
dependencies {
    api(projects.core.model)
    api(projects.core.common)
    api(libs.androidx.paging.common)
    api(libs.kotlinx.coroutines.core)

    testImplementation(projects.core.testing)
}
