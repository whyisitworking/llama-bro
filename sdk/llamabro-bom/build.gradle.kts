plugins {
    `java-platform`
    id("llamabro.publish")
}

description = "Llama Bro's bill of materials: one version for every Llama Bro module an app uses."

// The modules must match: the backends load native libraries the core was built with. Every published module (the ones
// that apply llamabro.publish), at the same version as this BOM (the catalog's llamabro version, set by
// llamabro.publish). No list is typed here: a module joins the BOM by applying its publish convention.
rootProject.subprojects.filter { it != project }.forEach { module ->
    module.pluginManager.withPlugin("llamabro.publish") {
        dependencies.constraints.add("api", dependencies.project(module.path))
    }
}
