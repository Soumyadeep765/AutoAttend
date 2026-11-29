package app.autoattend.telecom

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.autoattend.R
import app.autoattend.domain.gateway.CallPlaceException
import app.autoattend.domain.gateway.CallPlacer
import app.autoattend.ui.components.confirmHaptic
import app.autoattend.ui.theme.AutoAttendTheme
import app.autoattend.domain.model.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class DialerActivity : ComponentActivity() {
    @Inject lateinit var callPlacer: CallPlacer

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) placePending()
    }
    private var pendingNumber: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initial = intent?.data?.schemeSpecificPart.orEmpty().filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        setContent {
            AutoAttendTheme(ThemeMode.SYSTEM) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DialPad(
                        initial = initial,
                        onBack = { finish() },
                        onCall = { number -> requestCall(number) },
                    )
                }
            }
        }
    }

    private fun requestCall(number: String) {
        if (number.isBlank()) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            pendingNumber = number
            permission.launch(Manifest.permission.CALL_PHONE)
            return
        }
        try {
            callPlacer.placeManualCall(number)
        } catch (error: CallPlaceException) {
            Toast.makeText(this, error.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun placePending() {
        val number = pendingNumber ?: return
        pendingNumber = null
        requestCall(number)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialPad(
    initial: String,
    onBack: () -> Unit,
    onCall: (String) -> Unit,
) {
    var digits by rememberSaveable { mutableStateOf(initial) }
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.dial_pad_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                text = digits.ifBlank { stringResource(R.string.phone_hint) },
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
                color = if (digits.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("*", "0", "#"),
            )
            rows.forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { key ->
                        FilledIconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                digits += key
                            },
                            modifier = Modifier.heightIn(min = 64.dp),
                            shape = CircleShape,
                        ) {
                            Text(key, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { if (digits.isNotEmpty()) digits = digits.dropLast(1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.dial_backspace)) }
                Button(
                    onClick = {
                        view.confirmHaptic()
                        onCall(digits)
                    },
                    modifier = Modifier.heightIn(min = 56.dp),
                    enabled = digits.isNotBlank(),
                ) {
                    Icon(Icons.Filled.Call, contentDescription = null)
                    Text(stringResource(R.string.dial_call), modifier = Modifier.padding(start = 8.dp))
                }
            }
            Text(
                stringResource(R.string.emergency_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

internal fun telFrom(uri: Uri?): String = uri?.schemeSpecificPart.orEmpty()
