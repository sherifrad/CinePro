package com.example.security

import java.io.File

/**
 * Centralized input validation, path confinement, and query escaping utilities
 * protecting MediaStore relative paths, local LUT storage, and Google Drive API queries.
 */
object InputSanitizer {
    private val INVALID_PATH_CHARS = Regex("[^\\p{L}\\p{N} _\\-]")
    private val CONTROL_CHARS = Regex("[\\p{Cntrl}]")
    private val MULTI_SPACE = Regex("\\s+")

    /**
     * Produces a safe single-segment folder name strictly free of path traversal (`..`),
     * directory separators (`/`, `\`), and control characters for MediaStore RELATIVE_PATH.
     */
    fun sanitizeFolderName(raw: String?, fallback: String = "Reel_Project"): String {
        if (raw.isNullOrBlank()) return fallback
        val cleaned = raw
            .replace("..", "")
            .replace(CONTROL_CHARS, "")
            .replace(INVALID_PATH_CHARS, "_")
            .replace(MULTI_SPACE, " ")
            .trim(' ', '.', '_', '-')
            .take(48)
        return if (cleaned.isBlank()) fallback else cleaned
    }

    /**
     * Sanitizes a user-facing file name stem (e.g. for exported .cube files or Drive uploads).
     */
    fun sanitizeFileStem(raw: String?, fallback: String = "CineReel_LUT"): String {
        val base = sanitizeFolderName(raw, fallback).replace(' ', '_')
        return base.take(40).ifBlank { fallback }
    }

    /**
     * Escapes backslashes first and then single quotes for Google Drive API v3 `q` literals,
     * preventing query predicate injection via trailing backslashes or embedded quotes.
     */
    fun escapeDriveQueryLiteral(raw: String): String {
        return raw
            .replace(CONTROL_CHARS, "")
            .trim()
            .take(80)
            .replace("\\", "\\\\")
            .replace("'", "\\'")
    }

    /**
     * Enforces canonical directory confinement to prevent path traversal reads or deletes.
     */
    fun isFileConfinedInDir(target: File, baseDir: File): Boolean {
        return runCatching {
            val baseCanonical = baseDir.canonicalPath
            val targetCanonical = target.canonicalPath
            targetCanonical.startsWith(baseCanonical + File.separator)
        }.getOrDefault(false)
    }
}
