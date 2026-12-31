plugins {
    kotlin("jvm")
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(libs.bouncycastle)
    implementation(libs.jsch)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.sshd)
}

// Share the helper's canonical vectors without depending on the test working directory.
tasks.processTestResources {
    from(rootProject.file("tools/doxa-remote/canonical-vectors.json"))
}

tasks.test {
    val k5 = providers.environmentVariable("DOXA_K5_37").orElse("0")
    inputs.property("cloudK5", k5)
    environment("DOXA_K5_37", k5.get())
    if (k5.get() == "1") {
        // Keep fixture progress visible in the shared build monitor.
        outputs.upToDateWhen { false }
        testLogging.showStandardStreams = true
    }
    // A supplied local Linux helper enables the cross-language gate test.
    providers.environmentVariable("DOXA_GATE_BINARY").orNull?.let { binary ->
        inputs.file(binary).withPropertyName("gateBinary")
        environment("DOXA_GATE_BINARY", binary)
    }
    systemProperty("java.io.tmpdir", layout.buildDirectory.dir("tmp/test").get().asFile.absolutePath)
}

// Run explicitly on x86-64 Linux. Ordinary JVM tests need neither Android assets nor Rust.
tasks.register<Test>("checkCatalogInterop") {
    description = "Exercise catalog, v4 owner setup and enrollment with the packaged helper"
    dependsOn(":app:stageLibreRemote")
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter {
        includeTestsMatching("*.CatalogInteropTest.personalRecordsAndGate")
        includeTestsMatching("*.RemoteSetupTest")
        includeTestsMatching("*.OwnerBootstrapTest")
        includeTestsMatching("*.AdministratorInstallationTest")
        includeTestsMatching("*.PasswordProvisioningTest")
        includeTestsMatching("*.OwnerEnrollmentTest")
        includeTestsMatching("*.ReaderEnrollmentTest")
        includeTestsMatching("*.UserAccessTest")
        includeTestsMatching("*.GateTest")
        includeTestsMatching("*.GateReadersTest")
        includeTestsMatching("*.OwnerFallbackTest")
        includeTestsMatching("*.OwnerSftpScaleTest.withdrawnColdRebuild")
    }
    val assets = rootProject.layout.projectDirectory.dir("app/build/generated/doxaRemote/assets/doxa-remote")
    inputs.dir(assets)
    systemProperty("doxa.catalog.fixture.assets", assets.asFile.absolutePath)
    environment("DOXA_GATE_BINARY", assets.file("x86_64-unknown-linux-musl").asFile.absolutePath)
}

// Uses temporary server keys, an isolated helper home and synthetic large books on Linux.
tasks.test { exclude("**/OpenSshIntegration*.class") }
tasks.register<Test>("checkOpenSsh") {
    dependsOn(":app:stageLibreRemote")
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter { includeTestsMatching("*.OpenSshIntegration.roundTrips") }
    val assets = rootProject.file("app/build/generated/doxaRemote/assets/doxa-remote")
    val script = rootProject.file("tools/doxa-remote/ssh_fixture.py")
    inputs.dir(assets)
    inputs.file(script)
    systemProperty("stage4.assets",assets.absolutePath)
    systemProperty("stage4.server",script.absolutePath)
    testLogging.showStandardStreams = true
    outputs.upToDateWhen { false }
}

// Reuse the compiled test harness without embedding test server code in the APK.
val pixelClasspath = sourceSets["test"].runtimeClasspath
tasks.register("preparePixelSftp") {
    dependsOn(tasks.testClasses)
    val target = layout.buildDirectory.file("stage4-classpath")
    doLast { target.get().asFile.writeText(pixelClasspath.asPath) }
}

// Explicit Linux release rehearsal. Keep the previous verified assets before staging a new helper.
tasks.test { exclude("**/PreviousHandoff*.class") }
tasks.register<Test>("checkPreviousHandoff") {
    description = "Rehearse Owner withdrawal with the previous bundle and reactivation with the current bundle"
    dependsOn(":app:stageLibreRemote")
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter { includeTestsMatching("*.PreviousHandoff") }
    val previous = rootProject.file(providers.gradleProperty("previousHelperAssets").getOrElse("build/handoffV1/previous"))
    val current = rootProject.file("app/build/generated/doxaRemote/assets/doxa-remote")
    inputs.dir(previous)
    inputs.dir(current)
    systemProperty("doxa.previous.assets", previous.absolutePath)
    systemProperty("doxa.catalog.fixture.assets", current.absolutePath)
    environment("DOXA_GATE_BINARY", current.resolve("x86_64-unknown-linux-musl").absolutePath)
    outputs.upToDateWhen { false }
}
