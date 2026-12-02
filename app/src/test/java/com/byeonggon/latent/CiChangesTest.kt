package com.byeonggon.latent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * `scripts/ci-changes.sh`, which tells the Build workflow what a pull request needs, run on a repository of its own.
 * What it must never do is leave out a check a change needs: anything it cannot show to be documentation or a test
 * runs everything.
 */
class CiChangesTest {
    @get:Rule
    val repository = TemporaryFolder()

    private val script: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "scripts/ci-changes.sh") }
        .first { it.isFile }

    private fun run(vararg command: String, environment: Map<String, String> = emptyMap()): String {
        val process = ProcessBuilder(*command).directory(repository.root).redirectErrorStream(false)
            .also { it.environment().putAll(environment) }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val errors = process.errorStream.bufferedReader().readText()
        assertTrue("${command.joinToString(" ")} finished", process.waitFor(30, TimeUnit.SECONDS))
        // A step of the setup that failed would leave a change empty, which the script answers by running everything.
        assertEquals("${command.joinToString(" ")}: $errors", 0, process.exitValue())
        return output
    }

    private fun commit(vararg files: String): String {
        for (file in files) File(repository.root, file).apply { parentFile!!.mkdirs() }.appendText("$file\n")
        run("git", "add", "-A")
        run("git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-q", "--allow-empty", "-m", "change")
        return run("git", "rev-parse", "HEAD").trim()
    }

    /**
     * What the script says a pull request touching [files], and moving each of [moves] from its first path to its
     * second unchanged, needs, against a base that has every kind of file.
     */
    private fun needs(
        vararg files: String,
        moves: List<Pair<String, String>> = emptyList(),
        event: String = "pull_request",
        base: String? = null,
    ): String {
        assumeTrue("bash and git are there", File("/bin/bash").canExecute() && run("git", "--version").startsWith("git"))
        run("git", "init", "-q")
        val first = commit("README.md", "app/src/main/A.kt", "app/src/test/ATest.kt", "docs/A.md")
        for ((from, to) in moves) {
            File(repository.root, to).parentFile!!.mkdirs()
            run("git", "mv", from, to)
        }
        commit(*files)
        val output = run("/bin/bash", script.path, environment = mapOf("EVENT" to event, "BASE" to (base ?: first)))
        return output.lines().filter { it.isNotBlank() }.joinToString(" ")
    }

    @Test
    fun buildsNothingForTheDocumentationAlone() {
        assertEquals("build=false release=false", needs("docs/HANDOFF.md", "README.md", "store/listing.txt", "third_party/jxlatte/README.md"))
    }

    @Test
    fun runsTheTestsButBuildsNoReleaseForTheTestsAlone() {
        assertEquals("build=true release=false", needs("app/src/test/BTest.kt", "app/src/androidTest/COnDeviceTest.kt", "docs/A.md"))
    }

    @Test
    fun buildsEverythingForTheApp() {
        for (file in listOf("app/src/main/B.kt", "app/src/main/res/values/strings.xml", "app/build.gradle.kts", "app/notes.md")) {
            repository.root.listFiles()!!.forEach { it.deleteRecursively() }
            assertEquals(file, "build=true release=true", needs(file, "app/src/test/BTest.kt"))
        }
    }

    @Test
    fun buildsEverythingForAFileItDoesNotKnow() {
        for (file in listOf("gradle/libs.versions.toml", ".github/workflows/build.yml", "scripts/ci-changes.sh", "third_party/jxlatte/latent.patch", "LICENSE")) {
            repository.root.listFiles()!!.forEach { it.deleteRecursively() }
            assertEquals(file, "build=true release=true", needs(file))
        }
    }

    /** Git reports a file moved unchanged by its new path alone; the path it left counts too (Codex's review of PR 67). */
    @Test
    fun buildsEverythingForAFileMovedOutOfTheApp() {
        assertEquals("build=true release=true", needs(moves = listOf("app/src/main/A.kt" to "docs/A.kt")))
        repository.root.listFiles()!!.forEach { it.deleteRecursively() }
        assertEquals("build=true release=true", needs(moves = listOf("app/src/main/A.kt" to "app/src/test/A.kt")))
    }

    @Test
    fun buildsEverythingOnMainAndOnRequest() {
        assertEquals("build=true release=true", needs("docs/A.md", event = "push"))
        repository.root.listFiles()!!.forEach { it.deleteRecursively() }
        assertEquals("build=true release=true", needs("docs/A.md", event = "workflow_dispatch"))
    }

    @Test
    fun buildsEverythingWhenTheComparisonFailsOrFindsNothing() {
        assertEquals("build=true release=true", needs("docs/A.md", base = "0123456789abcdef0123456789abcdef01234567"))
        repository.root.listFiles()!!.forEach { it.deleteRecursively() }
        assertEquals("build=true release=true", needs("docs/A.md", base = ""))
        repository.root.listFiles()!!.forEach { it.deleteRecursively() }
        assertEquals("build=true release=true", needs())
    }
}
