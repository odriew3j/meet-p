// Optional Runflare mirrors for networks that cannot reach Google/Maven repositories.
// Use it with: gradlew --init-script mirror.init.gradle.kts <tasks>
// CI and other machines are unaffected unless they pass this file.

fun RepositoryHandler.useMirror() {
    clear()
    listOf(
        "https://mirror-maven.runflare.com/android/maven2/",
        "https://mirror-maven.runflare.com/maven2/",
        "https://mirror-maven.runflare.com/gradle-plugins/",
    ).forEach { mirror -> maven { setUrl(mirror) } }
}

settingsEvaluated {
    pluginManagement.repositories.useMirror()
    dependencyResolutionManagement.repositories.useMirror()
}
