package com.feurtok.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.feurtok.app.BuildConfig
import com.feurtok.app.ui.MonochromeTokens
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class ReleaseInfo(
    val version: String,
    val notes: String,
    val htmlUrl: String,
)

/**
 * Lightweight GitHub Releases update checker using standard HttpURLConnection.
 */
object UpdateChecker {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun check(
        context: Context,
        manual: Boolean,
        onUpdateAvailable: (ReleaseInfo) -> Unit = {},
    ) {
        val repo = BuildConfig.GITHUB_REPO.trim()
        if (repo.isEmpty()) {
            if (manual) {
                MonochromeTokens.showMonochromeCard(
                    context = context,
                    title = "Updates not configured",
                    body = "Set feurtok.repo=<owner>/FeurTok in gradle.properties before building to enable GitHub release checks.",
                    primaryLabel = "Close",
                    onPrimary = {},
                )
            }
            return
        }

        executor.execute {
            val result = fetchLatestRelease(repo)
            mainHandler.post {
                if (result == null) {
                    if (manual) {
                        MonochromeTokens.showMonochromeCard(
                            context = context,
                            title = "Could not check updates",
                            body = "No GitHub release was reachable for $repo right now.",
                            primaryLabel = "Close",
                            onPrimary = {},
                        )
                    }
                    return@post
                }

                if (isNewerVersion(result.version, BuildConfig.VERSION_NAME)) {
                    onUpdateAvailable(result)
                    showUpdateCard(context, result)
                } else if (manual) {
                    MonochromeTokens.showMonochromeCard(
                        context = context,
                        title = "You are up to date",
                        body = "FeurTok v${BuildConfig.VERSION_NAME} is the latest release.",
                        primaryLabel = "Close",
                        onPrimary = {},
                    )
                }
            }
        }
    }

    private fun showUpdateCard(context: Context, release: ReleaseInfo) {
        val notesPreview = release.notes.trim().ifEmpty { "A new FeurTok release is available on GitHub." }
            .take(400)
        MonochromeTokens.showMonochromeCard(
            context = context,
            title = "Update available (${release.version})",
            body = notesPreview,
            primaryLabel = "Open release",
            secondaryLabel = "Later",
            onPrimary = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl))
                context.startActivity(intent)
            },
        )
    }

    private fun fetchLatestRelease(repo: String): ReleaseInfo? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://api.github.com/repos/$repo/releases/latest")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "FeurTok/${BuildConfig.VERSION_NAME}")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            val htmlUrl = json.optString("html_url").trim()
            val notes = json.optString("body").trim()
            if (tag.isEmpty() || htmlUrl.isEmpty()) null else ReleaseInfo(tag, notes, htmlUrl)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    internal fun isNewerVersion(remoteTag: String, localVersion: String): Boolean {
        val remoteParts = parseSemver(remoteTag)
        val localParts = parseSemver(localVersion)
        val len = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until len) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseSemver(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        return clean.split('.').map { it.toIntOrNull() ?: 0 }
    }
}
