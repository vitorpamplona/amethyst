// Compose resources match a locale on `Locale.getLanguage()`, and three languages have two answers:
// the legacy code (`in` Indonesian, `iw` Hebrew, `ji` Yiddish) on Android 14 and older, the current
// one (`id`, `he`, `yi`) on desktop Java 17+ and on Android 15+ for apps targeting it. A `values-in`
// folder alone left desktop and Android 15+ users in English. A catalog keeps one folder people
// edit (the legacy code, as Android's `res/` uses), and the build serves it under both codes; a
// missing folder is skipped. Android's own `res/` needs nothing: the framework hands the resource
// system the legacy code whatever Locale reports.
//
// Applied by every module with a string catalog (`:commonsUI`, each `:features:<name>UI`). The module
// then points Compose resources at the result:
//   compose.resources { customDirectory("commonMain", layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir })) }
val legacyLanguageAliases = mapOf("in" to "id", "iw" to "he", "ji" to "yi")
val composeResourcesSource = layout.projectDirectory.dir("src/commonMain/composeResources")

tasks.register<Sync>("aliasLegacyLanguageFolders") {
    // Locals, so the doFirst action captures only these and not the build script
    // (a script reference cannot go into the configuration cache).
    val source = composeResourcesSource
    val aliases = legacyLanguageAliases
    from(source)
    aliases.forEach { (legacy, current) ->
        from(source.dir("values-$legacy")) { into("values-$current") }
    }
    into(layout.buildDirectory.dir("generated/composeResourcesWithAliases/commonMain"))
    doFirst {
        aliases.forEach { (legacy, current) ->
            check(!source.dir("values-$current").asFile.exists()) {
                "composeResources/values-$current is generated from values-$legacy; edit that folder instead"
            }
        }
    }
}
