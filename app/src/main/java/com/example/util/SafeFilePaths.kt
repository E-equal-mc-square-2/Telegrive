package com.example.util

import java.io.File

/**
 * Sanitizes untrusted display/document filenames and guarantees resolved files
 * stay strictly inside their intended parent directory.
 */
object SafeFilePaths {
    private val INVALID_CHARS = Regex("""[\\/\u0000-\u001F:*?"<>|]""")
    private val MULTI_UNDERSCORES = Regex("""_+""")

    fun sanitizeFileName(raw: String, fallback: String = "file"): String {
        val stripped = raw
            .replace(INVALID_CHARS, "_")
            .replace("..", "_")
            .replace(MULTI_UNDERSCORES, "_")
            .trim()
            .trim('.')
            .take(180)
        return stripped.ifBlank { fallback }
    }

    fun resolveChildFile(parentDir: File, fileName: String, fallback: String = "file"): File {
        val safeName = sanitizeFileName(fileName, fallback)
        val canonicalParent = parentDir.canonicalFile
        val candidate = File(canonicalParent, safeName).canonicalFile
        val parentPath = canonicalParent.path.trimEnd(File.separatorChar) + File.separator
        require(candidate.path.startsWith(parentPath)) {
            "Resolved path escaped target directory"
        }
        return candidate
    }
}
