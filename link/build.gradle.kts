// Pure-Kotlin wire protocol shared by the watch app (:app) and the phone companion (:mobile).
// org.json ships with Android, so it is compile-only here and a real artifact only in tests.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    compileOnly("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
