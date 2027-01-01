plugins {
    java
}

repositories {
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    implementation("me.champeau.gradle:japicmp-gradle-plugin:0.4.6")

    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
}

tasks.test {
    useJUnitPlatform()
}
