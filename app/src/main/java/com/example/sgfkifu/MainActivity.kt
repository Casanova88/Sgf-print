package com.example.sgfkifu

import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                SgfKifuScreen()
            }
        }
    }
}

@Composable
fun SgfKifuScreen() {
    val context = LocalContext.current
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusText by remember { mutableStateOf("Pick an .sgf file to render a kifu image.") }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val sgfText = context.contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            val game = SgfParser.parse(sgfText)
            val rendered = KifuRenderer.render(game, widthPx = 1800)
            previewBitmap = rendered.bitmap
            statusText = "${game.blackName} vs ${game.whiteName} • ${game.moves.size} moves • ${rendered.koRecaptures.size} ko recaptures"
        } catch (e: Exception) {
            statusText = "Failed to parse SGF: ${e.message}"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { picker.launch(arrayOf("*/*")) }) {
                Text("Select SGF")
            }
            Button(
                enabled = previewBitmap != null,
                onClick = {
                    val bmp = previewBitmap ?: return@Button
                    val saved = KifuRenderer.savePngToGallery(
                        context = context,
                        bitmap = bmp,
                        fileName = "kifu_${System.currentTimeMillis()}"
                    )
                    Toast.makeText(
                        context,
                        if (saved != null) "Saved to Pictures/SgfKifu" else "Save failed",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            ) {
                Text("Save PNG")
            }
        }

        Text(statusText, style = MaterialTheme.typography.bodyMedium)

        previewBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Rendered Go Kifu",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
