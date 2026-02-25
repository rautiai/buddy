
package com.example.buddy

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.buddy.ui.theme.BuddyTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import com.example.buddy.BuildConfig

class MainActivity : ComponentActivity(), RecognitionListener {

    private var model: Model? = null
    private var speechService: SpeechService? = null
    private val uiState = mutableStateOf("Initializing...")
    private var isActivated = false
    private val openAiService by lazy {
        OpenAiService(BuildConfig.OPENAI_API_KEY)
    }
    private var audioRecord: AudioRecord? = null
    private var isRecording = false

    // Register for the permission result
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            initializeVosk()
        } else {
            uiState.value = "Permission denied. Please grant microphone permission in settings."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            BuddyTheme {
                WakeWordScreen(uiState.value)
            }
        }

        // Check for permission and launch the permission request if not granted
        when (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)) {
            PackageManager.PERMISSION_GRANTED -> initializeVosk()
            else -> requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun initializeVosk() {
        uiState.value = "Loading model..."
        StorageService.unpack(this, "model", "model",
            { model: Model? ->
                this.model = model
                uiState.value = "Sano 'Hei Buddy'"
                startListening()
            },
            { exception: IOException? ->
                uiState.value = "Failed to unpack model: ${exception?.message}"
            })
    }

    private fun startListening() {
        isActivated = false // Reset the flag
        model?.let {
            // The fourth argument is the list of keywords. The recognizer will be optimized for them.
            val recognizer = Recognizer(model, 16000.0f, "[\"hey buddy\", \"oh yeah\"]")
            speechService = SpeechService(recognizer, 16000.0f)
            speechService?.startListening(this)
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        hypothesis?.let {
            val json = JSONObject(it)
            val partialText = json.getString("partial")
            if (partialText.contains("hey buddy") && !isActivated) {
                isActivated = true
                uiState.value = "Kuuntelen..."
                speechService?.stop()
                startRecording()
            }
        }
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val bufferSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        audioRecord = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize)
        audioRecord?.startRecording()
        isRecording = true

        lifecycleScope.launch {
            delay(5000) // Record for 5 seconds
            stopRecording()
        }
    }

    private fun stopRecording() {
        if (isRecording) {
            audioRecord?.stop()
            audioRecord?.release()
            isRecording = false
            uiState.value = "Ajattelen..."
            processAudio()
        }
    }

    private fun processAudio() {
        val audioFile = File(cacheDir, "recorded_audio.wav")
        // The audioRecord?.read(...) part would be more complex, for simplicity we create an empty file
        // In a real app you would write the audio data from the AudioRecord instance to the file
        audioFile.createNewFile()

        lifecycleScope.launch {
            val transcription = openAiService.transcribeAudio(audioFile)
            if (transcription != null) {
                val chatResponse = openAiService.getChatResponse(transcription)
                uiState.value = chatResponse ?: "En ymmärtänyt."
            } else {
                uiState.value = "Transkriptio epäonnistui."
            }
            delay(5000) // Show response for 5 seconds
            uiState.value = "Sano 'Hei Buddy'"
            startListening()
        }
    }


    override fun onResult(hypothesis: String?) {
        // We now handle the activation in onPartialResult for faster response.
    }

    override fun onFinalResult(hypothesis: String?) {}

    override fun onError(exception: Exception?) {
        uiState.value = "Error: ${exception?.message}"
    }

    override fun onTimeout() {
        speechService?.startListening(this) // Restart listening on timeout
    }

    override fun onDestroy() {
        super.onDestroy()
        speechService?.stop()
        speechService?.shutdown()
        model?.close()
    }
}

@Composable
fun WakeWordScreen(text: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 32.sp,
            textAlign = TextAlign.Center
        )
    }
}
