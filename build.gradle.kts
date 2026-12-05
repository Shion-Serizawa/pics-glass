plugins {
    id("com.android.application") version "9.4.0" apply false
    id("org.jetbrains.kotlin.android") version "2.4.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20" apply false
    id("org.jetbrains.compose") version "1.12.0" apply false
}

// 依存はバージョンを lockfile で、中身を gradle/verification-metadata.xml の sha256 で固定する。
// 更新するときは README の「依存の更新」を参照
buildscript {
    configurations.classpath { resolutionStrategy.activateDependencyLocking() }
}
allprojects {
    dependencyLocking { lockAllConfigurations() }
}
