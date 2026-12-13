plugins {
    kotlin("jvm") version "2.5.0"
    application
    id("org.graalvm.buildtools.native") version "1.1.21"
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1"
    id("dev.detekt") version "2.0.0-alpha.8"
}

group = "io.openrise.stegorouter"
version = "1.0-SNAPSHOT"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")

    implementation("dev.tamboui:tamboui-tui:0.7.0")
    implementation("dev.tamboui:tamboui-jline3-backend:0.7.0")
    implementation("info.picocli:picocli:4.7.7")

    implementation("com.google.code.gson:gson:2.15.0")

    testImplementation(kotlin("test"))
    testImplementation("org.mockito.kotlin:mockito-kotlin:6.4.0")
    testImplementation("org.assertj:assertj-core:3.27.7")
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("$projectDir/config/detekt/detekt.yml"))
}

application {
    mainClass.set("io.openrise.stegorouter.ui.StegoRouterAppKt")
}

graalvmNative {
    binaries {
        named("main") {
            imageName.set("stegorouter")
            mainClass.set("io.openrise.stegorouter.ui.StegoRouterAppKt")
            buildArgs.addAll(
                "-H:+ReportExceptionStackTraces",
                "--initialize-at-run-time=sun.awt.X11.XWM",
                "--initialize-at-run-time=sun.awt.X11.XToolkit",
                "--initialize-at-run-time=sun.java2d.SunGraphicsEnvironment"
            )
        }
    }
    agent {
        defaultMode.set("standard")
    }
}
