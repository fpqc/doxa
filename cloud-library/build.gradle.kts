plugins {
    kotlin("jvm")
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(21) }

dependencies {
    compileOnly("com.github.luben:zstd-jni:1.5.7-4")
    testImplementation("com.github.luben:zstd-jni:1.5.7-4")
    implementation("com.github.mwiede:jsch:2.28.9")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:${libs.versions.kotlinxCoroutines.get()}")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.apache.sshd:sshd-sftp:2.19.0")
}

tasks.test {
    systemProperty("java.io.tmpdir", layout.buildDirectory.dir("tmp/test").get().asFile.absolutePath)
}

tasks.register<JavaExec>("measureV3") {
    description = "Measure disposable v3 workloads with a virtual RTT clock"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("io.github.fpqc.doxa.cloudlibrary.v3.MeasureV3")
    maxHeapSize = "512m"
}

// Run explicitly on x86-64 Linux. Ordinary JVM tests need neither Android assets nor Rust.
tasks.register<Test>("checkCatalogInterop") {
    description = "Round-trip a disposable shared catalog between SSHD and the packaged helper"
    dependsOn(":app:stageLibreRemote")
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter { includeTestsMatching("*.RemoteSetupTest.sftpOnlyLoopback") }
    val assets = rootProject.layout.projectDirectory.dir("app/build/generated/doxaRemote/assets/doxa-remote")
    inputs.dir(assets)
    systemProperty("doxa.catalog.fixture.assets", assets.asFile.absolutePath)
}
