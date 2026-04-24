plugins {
    kotlin("jvm") version "2.2.21"
}

group = "com.github.nmicra"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {

    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.3.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("com.typesafe:config:1.4.3")
//    implementation("ai.djl:api:0.36.0")
//    runtimeOnly("ai.djl.pytorch:pytorch-engine:0.36.0")

    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

tasks.test {
    useJUnitPlatform()
}