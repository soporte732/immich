package com.immich.tv.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.immich.tv.ui.theme.ImmichColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PinDialog(
    title: String,
    subtitle: String,
    errorMessage: String? = null,
    showRemovePinOption: Boolean = false,
    onPinComplete: (String) -> Unit,
    onRemovePin: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var entered by remember(title, subtitle) { mutableStateOf("") }
    val firstDigitFocus = remember { FocusRequester() }

    LaunchedEffect(title, subtitle) {
        runCatching { firstDigitFocus.requestFocus() }
    }

    fun appendDigit(digit: String) {
        if (entered.length < 4) {
            val next = entered + digit
            entered = next
            if (next.length == 4) {
                onPinComplete(next)
                entered = ""
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.82f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(ImmichColors.Surface)
                    .border(1.dp, ImmichColors.Primary.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 32.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    color = ImmichColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    color = ImmichColors.TextSecondary,
                    fontSize = 14.sp
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (i in 0 until 4) {
                        val filled = i < entered.length
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (filled) ImmichColors.Primary else Color.Transparent)
                                .border(
                                    width = 2.dp,
                                    color = if (filled) ImmichColors.Primary else ImmichColors.TextSecondary,
                                    shape = CircleShape
                                )
                        )
                    }
                }

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = errorMessage,
                        color = ImmichColors.Danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9")
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { rowDigits ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rowDigits.forEach { d ->
                                val btnModifier = if (d == "1") {
                                    Modifier.width(88.dp).focusRequester(firstDigitFocus)
                                } else {
                                    Modifier.width(88.dp)
                                }
                                Button(
                                    onClick = { appendDigit(d) },
                                    modifier = btnModifier
                                ) {
                                    Text(text = d, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
                            modifier = Modifier.width(88.dp)
                        ) {
                            Text(text = "⌫", fontSize = 18.sp)
                        }
                        Button(
                            onClick = { appendDigit("0") },
                            modifier = Modifier.width(88.dp)
                        ) {
                            Text(text = "0", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.width(88.dp)
                        ) {
                            Text(text = "Salir", fontSize = 13.sp)
                        }
                    }
                }

                if (showRemovePinOption && onRemovePin != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(onClick = onRemovePin) {
                        Text(text = "Quitar PIN de este perfil", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
