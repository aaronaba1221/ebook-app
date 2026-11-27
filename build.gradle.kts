// SPDX-License-Identifier: GPL-3.0-or-later
// Root build: plugin versions only (declared once so every module shares one classloader).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

// One entry point for the F-Droid gate: fails if the free runtime classpath contains a Google SDK (see :app).
tasks.register("checkFreeClasspath") {
    group = "verification"
    description = "Fails if :app's free runtime classpaths contain com.google.android.gms, com.google.firebase, com.google.mlkit, io.legere or *pdfium*."
    dependsOn(":app:checkFreeClasspath")
}
