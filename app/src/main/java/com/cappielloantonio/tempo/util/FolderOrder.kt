package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child

/**
 * The order of a music folder's contents (B12, Tempus a50de1e4): subfolders first, by title
 * (case-insensitive, so year-prefixed album folders come in year order), then files by disc and
 * track number. Items that tie keep the server's order.
 */
object FolderOrder {
    @JvmStatic
    fun sorted(children: List<Child>?): List<Child> {
        if (children == null) return emptyList()
        return children.sortedWith(
            compareBy<Child> { if (it.isDir) 0 else 1 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { if (it.isDir) it.title.orEmpty() else "" }
                .thenBy { if (it.isDir) 0 else it.discNumber ?: 0 }
                .thenBy { if (it.isDir) 0 else it.track ?: 0 }
        )
    }

    /** Whether "play folder" queues this item: an audio file, not a folder or a video. */
    @JvmStatic
    fun isPlayableSong(child: Child): Boolean = !child.isDir && !child.isVideo
}
