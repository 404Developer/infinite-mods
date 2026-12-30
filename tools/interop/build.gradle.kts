// Test-only Hytale plugin. Compile against public Infinite API without access to Stowage.
plugins {
    id("infinite.mod")
}

version = "0.1.0"

infiniteMod {
    group = "Trial"
    name = "Interop"
    displayName = "Interoperability fixture"
    description = "A separate inventory, energy and fluid provider for disposable test worlds."
    mainClass = "example.interop.Interop"
    dependencies.put("Infinite:API", ">=0.10.0")
    dependencies.put("Hytale:BlockModule", "*")
}

dependencies {
    compileOnly(project(":api"))
}
