package com.sin.fileexplorer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.util.zip.ZipInputStream

private val Black = Color(0xFF090B0A)
private val Gold = Color(0xFFD6AD55)
private val Jade = Color(0xFF36A889)

class MainActivity : ComponentActivity() {
    private var selectedTree by mutableStateOf<Uri?>(null)
    private var currentFolder by mutableStateOf<DocumentFile?>(null)
    private var entries by mutableStateOf<List<DocumentFile>>(emptyList())
    private var status by mutableStateOf("Choose a storage folder to begin.")
    private var query by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var pendingDelete by mutableStateOf<DocumentFile?>(null)
    private var pendingMove by mutableStateOf<DocumentFile?>(null)

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                selectedTree = uri
                currentFolder = DocumentFile.fromTreeUri(this, uri)
                refresh()
                status = "Storage folder granted. Hidden files are included when Android exposes them."
            } catch (e: Exception) { status = "Could not retain folder permission: ${e.message}" }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Black, surface = Color(0xFF151A17), primary = Gold,
                secondary = Jade, onBackground = Color.White, onSurface = Color.White
            )) {
                Surface(Modifier.fillMaxSize(), color = Black) {
                    Column(Modifier.fillMaxSize().padding(14.dp)) {
                        Text("SiN FILE EXPLORER", color = Gold, style = MaterialTheme.typography.headlineSmall)
                        Text("Universal storage discovery • local-first", color = Jade)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { folderPicker.launch(null) }) { Text("Choose storage") }
                            OutlinedButton(onClick = {
                                currentFolder = selectedTree?.let { DocumentFile.fromTreeUri(this@MainActivity, it) }
                                refresh()
                            }) { Text("Root") }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = query, onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(), label = { Text("Search names, extensions, folders") },
                            singleLine = true
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = selectedTree != null && !busy, onClick = { search() }) { Text("Deep search") }
                            OutlinedButton(onClick = { query = ""; refresh() }) { Text("Clear") }
                        }
                        Text(status, color = Jade, style = MaterialTheme.typography.bodySmall)
                        Text(currentFolder?.uri?.lastPathSegment ?: "No folder selected", color = Gold, maxLines = 2)
                        LazyColumn(Modifier.weight(1f)) {
                            items(entries, key = { it.uri.toString() }) { file ->
                                FileRow(
                                    file = file,
                                    onOpen = { openOrBrowse(file) },
                                    onRename = { rename(file) },
                                    onCopy = { transfer(file, move = false) },
                                    onMove = { pendingMove = file },
                                    onZip = { if (file.name?.endsWith(".zip", true) == true) extractZip(file) },
                                    onDelete = { pendingDelete = file }
                                )
                                HorizontalDivider(color = Color(0xFF303A34))
                            }
                        }
                    }
                    pendingMove?.let { file ->
                        AlertDialog(
                            onDismissRequest = { pendingMove = null },
                            title = { Text("Move this item?") },
                            text = { Text("This copies ${file.name} to the selected folder and then removes the original. Keep a separate backup first.") },
                            confirmButton = { TextButton(onClick = {
                                transfer(file, move = true)
                                pendingMove = null
                            }) { Text("Move", color = Gold) } },
                            dismissButton = { TextButton(onClick = { pendingMove = null }) { Text("Cancel") } }
                        )
                    }
                    pendingDelete?.let { file ->
                        AlertDialog(
                            onDismissRequest = { pendingDelete = null },
                            title = { Text("Delete this item?") },
                            text = { Text("This permanently removes ${file.name}. This action cannot always be undone.") },
                            confirmButton = { TextButton(onClick = {
                                val ok = runCatching { file.delete() }.getOrDefault(false)
                                status = if (ok) "Deleted ${file.name}" else "Delete failed or permission denied"
                                pendingDelete = null
                                refresh()
                            }) { Text("Delete", color = Color.Red) } },
                            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
                        )
                    }
                }
            }
        }
    }

    private fun refresh() {
        entries = currentFolder?.listFiles()?.sortedWith(
            compareByDescending<DocumentFile> { it.isDirectory }.thenBy { it.name?.lowercase() }
        ) ?: emptyList()
    }

    private fun search() {
        val root = selectedTree?.let { DocumentFile.fromTreeUri(this, it) } ?: return
        busy = true
        Thread {
            val found = mutableListOf<DocumentFile>()
            val stack = ArrayDeque<DocumentFile>()
            stack.add(root)
            val needle = query.trim().lowercase()
            var visited = 0
            while (stack.isNotEmpty() && visited < 50000) {
                val dir = stack.removeLast()
                val children = runCatching { dir.listFiles().toList() }.getOrDefault(emptyList())
                for (child in children) {
                    visited++
                    val name = child.name.orEmpty()
                    if (needle.isBlank() || name.lowercase().contains(needle)) found.add(child)
                    if (child.isDirectory && !child.uri.toString().contains("/Android/data/") &&
                        !child.uri.toString().contains("/Android/obb/")) stack.add(child)
                }
            }
            runOnUiThread {
                entries = found.sortedBy { it.name?.lowercase() }
                status = "Search examined up to $visited entries; ${found.size} matches. Android may hide protected folders."
                busy = false
            }
        }.start()
    }

    private fun openOrBrowse(file: DocumentFile) {
        if (file.isDirectory) {
            currentFolder = file
            refresh()
            return
        }
        try {
            val mime = contentResolver.getType(file.uri) ?: "*/*"
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(file.uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) { status = "No installed app can open this file." }
    }

    private fun rename(file: DocumentFile) {
        val old = file.name ?: return
        val ext = old.substringAfterLast('.', "")
        val newName = if (ext.isBlank()) "$old-renamed" else old.substringBeforeLast('.') + "-renamed." + ext
        val ok = runCatching { file.renameTo(newName) }.getOrDefault(false)
        status = if (ok) "Renamed to $newName" else "Rename failed or permission denied"
        refresh()
    }

    private fun transfer(file: DocumentFile, move: Boolean) {
        val dest = currentFolder ?: return
        if (file.uri == dest.uri || file.name == null) { status = "Choose a different destination folder."; return }
        try {
            if (dest.findFile(file.name!!) != null)
                throw IllegalStateException("A file with that name already exists; nothing was overwritten")
            val target = dest.createFile(file.type ?: "application/octet-stream", file.name!!)
                ?: throw IllegalStateException("Destination could not be created")
            contentResolver.openInputStream(file.uri).use { input ->
                contentResolver.openOutputStream(target.uri, "w").use { output ->
                    requireNotNull(input).copyTo(requireNotNull(output))
                }
            }
            if (move && !file.delete()) throw IllegalStateException("Copy completed but original could not be removed")
            status = if (move) "Moved ${file.name}" else "Copied ${file.name}"
            refresh()
        } catch (e: Exception) { status = "Transfer failed: ${e.message}" }
    }

    private fun extractZip(zip: DocumentFile) {
        val dest = currentFolder ?: return
        try {
            ZipInputStream(BufferedInputStream(requireNotNull(contentResolver.openInputStream(zip.uri)))).use { zis ->
                var entry = zis.nextEntry
                var count = 0
                while (entry != null && count < 10000) {
                    val safe = entry.name.replace("\\", "/")
                    if (safe.startsWith("/") || safe.split("/").any { it == ".." })
                        throw SecurityException("Unsafe ZIP path rejected")
                    var parent = dest
                    val parts = safe.split("/").filter { it.isNotBlank() }
                    for (part in parts.dropLast(if (entry.isDirectory) 0 else 1)) {
                        parent = parent.findFile(part) ?: parent.createDirectory(part)
                            ?: throw IllegalStateException("Cannot create folder")
                    }
                    if (!entry.isDirectory && parts.isNotEmpty()) {
                        if (parent.findFile(parts.last()) != null)
                            throw IllegalStateException("${parts.last()} already exists; extraction stopped to avoid overwriting")
                        val out = parent.createFile("application/octet-stream", parts.last())
                            ?: throw IllegalStateException("Cannot create ${parts.last()}")
                        contentResolver.openOutputStream(out.uri).use { output ->
                            requireNotNull(output).use { zis.copyTo(it) }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                    count++
                }
            }
            status = "ZIP extraction finished. Existing files were not intentionally overwritten."
            refresh()
        } catch (e: Exception) { status = "ZIP extraction failed: ${e.message}" }
    }
}

@Composable
private fun FileRow(
    file: DocumentFile, onOpen: () -> Unit, onRename: () -> Unit,
    onCopy: () -> Unit, onMove: () -> Unit, onZip: () -> Unit, onDelete: () -> Unit
) {
    var showActions by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { onOpen() }.padding(vertical = 9.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text((if (file.isDirectory) "📁 " else "📄 ") + (file.name ?: "(unnamed)"),
                color = if (file.isDirectory) Gold else Color.White, modifier = Modifier.weight(1f))
            Text(if (file.isDirectory) "Folder" else readableSize(file.length()), color = Jade)
        }
        Text("Modified: ${file.lastModified()} • ${file.uri}", color = Color.LightGray,
            style = MaterialTheme.typography.labelSmall, maxLines = 2)
        TextButton(onClick = { showActions = !showActions }) {
            Text(if (showActions) "Hide actions" else "File actions")
        }
        if (showActions) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onRename) { Text("Rename") }
                TextButton(onClick = onCopy) { Text("Copy here") }
                TextButton(onClick = onMove) { Text("Move here") }
                if (file.name?.endsWith(".zip", true) == true) TextButton(onClick = onZip) { Text("Extract") }
                TextButton(onClick = onDelete) { Text("Delete", color = Color.Red) }
            }
        }
    }
}

private fun readableSize(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KB"
    else -> "${size / (1024 * 1024)} MB"
}
