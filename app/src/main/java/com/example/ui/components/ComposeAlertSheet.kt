package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.MessageCategory
import com.example.data.PulseLinkRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposeAlertSheet(
    initialTitle: String = "",
    initialBody: String = "",
    initialSourceApp: String = "",
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSend: (MessageCategory, String, String, String?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var category by remember {
        mutableStateOf(
            if (initialBody.startsWith("http://") || initialBody.startsWith("https://")) {
                MessageCategory.LINK
            } else {
                MessageCategory.NOTIFICATION
            }
        )
    }
    var title by remember { mutableStateOf(initialTitle) }
    var body by remember { mutableStateOf(initialBody) }
    var sourceApp by remember { mutableStateOf(initialSourceApp) }

    val canSend = title.isNotBlank() && body.isNotBlank() && !isBusy

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text(
                    text = "Share to Linked Phone",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Relays instantly with a live alert on the paired device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MessageCategory.entries.forEach { option ->
                    val icon = when (option) {
                        MessageCategory.NOTIFICATION -> Icons.Outlined.NotificationsActive
                        MessageCategory.TEXT -> Icons.Outlined.ChatBubbleOutline
                        MessageCategory.URGENT -> Icons.Outlined.PriorityHigh
                        MessageCategory.LINK -> Icons.Outlined.Link
                    }
                    FilterChip(
                        selected = category == option,
                        onClick = { category = option },
                        label = { Text(option.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.testTag("compose_category_${option.name.lowercase()}"),
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(PulseLinkRepository.MAX_TITLE_LEN) },
                label = { Text("Title or sender") },
                placeholder = { Text("e.g. Messages · Mom, Delivery Update") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_title_input"),
            )

            OutlinedTextField(
                value = sourceApp,
                onValueChange = { sourceApp = it.take(PulseLinkRepository.MAX_SOURCE_APP_LEN) },
                label = { Text("Source app (optional)") },
                placeholder = { Text("e.g. Messages, Calendar, Share Sheet") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_source_input"),
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it.take(PulseLinkRepository.MAX_BODY_LEN) },
                label = { Text("Message or notification text") },
                placeholder = { Text("Type or paste text to relay in real time…") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_body_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        onSend(
                            category,
                            title.trim(),
                            body.trim(),
                            sourceApp.trim().ifBlank { null },
                        )
                    },
                    enabled = canSend,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("compose_send_button"),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Relay Now")
                    }
                }
            }
        }
    }
}
