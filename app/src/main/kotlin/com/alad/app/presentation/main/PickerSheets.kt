package com.alad.app.presentation.main

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alad.app.R
import com.alad.app.core.config.AppConstants
import com.alad.app.presentation.components.AladTestTags
import com.alad.app.ui.theme.AladMotion
import com.alad.app.ui.theme.LocalEditorialColors
import com.alad.app.ui.theme.LocalSmoothPastelColors
import com.alad.app.ui.theme.rememberMotionPolicy
import kotlinx.coroutines.launch

data class PickerOption(
    val value: String,
    val label: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerBottomSheet(
    title: String,
    options: List<PickerOption>,
    selectedValue: String,
    searchable: Boolean,
    searchPlaceholder: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null
) {
    val motionPolicy = rememberMotionPolicy()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dismissAnimated: () -> Unit = {
        if (motionPolicy.reducedMotion) {
            onDismiss()
        } else {
            scope.launch {
                runCatching { sheetState.hide() }
                onDismiss()
            }
        }
    }

    val smooth = LocalSmoothPastelColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = smooth.card,
        contentColor = smooth.ink,
        tonalElevation = 0.dp
    ) {
        PickerBottomSheetContent(
            title = title,
            subtitle = subtitle,
            options = options,
            selectedValue = selectedValue,
            searchable = searchable,
            searchPlaceholder = searchPlaceholder,
            onSelect = {
                onSelect(it)
                dismissAnimated()
            },
            onDismiss = dismissAnimated
        )
    }
}

@Composable
fun PickerBottomSheetContent(
    title: String,
    options: List<PickerOption>,
    selectedValue: String,
    searchable: Boolean,
    searchPlaceholder: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    val motionPolicy = rememberMotionPolicy()
    var query by rememberSaveable { mutableStateOf("") }

    val filtered = remember(options, query) {
        val q = query.trim()
        if (q.isEmpty()) options else options.filter {
            it.label.contains(q, ignoreCase = true) || it.value.contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (searchable) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(searchPlaceholder) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .animateContentSize(animationSpec = AladMotion.sheetContentSizeSpec(motionPolicy))
        ) {
            if (filtered.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_matching_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.value }) { opt ->
                        val isSelected = opt.value.equals(selectedValue, ignoreCase = true)
                        val editorial = LocalEditorialColors.current
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.onBackground else editorial.outlineHairline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .semantics { selected = isSelected }
                                .clickable(role = Role.Button) {
                                    onSelect(opt.value)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveMixerBottomSheet(
    dubbingVol: Float,
    isDubbingMuted: Boolean,
    originalVol: Float,
    isOriginalMuted: Boolean,
    onDubbingVolChange: (Float) -> Unit,
    onToggleDubbingMute: () -> Unit,
    onOriginalVolChange: (Float) -> Unit,
    onToggleOriginalMute: () -> Unit,
    onDismiss: () -> Unit,
    lockOriginalFloor: Boolean = false,
    voiceClarityEqEnabled: Boolean = true,
    inputBgmFilterEnabled: Boolean = false,
    onToggleVoiceClarityEq: (Boolean) -> Unit = {},
    onToggleInputBgmFilter: (Boolean) -> Unit = {}
) {
    val motionPolicy = rememberMotionPolicy()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dismissAnimated: () -> Unit = {
        if (motionPolicy.reducedMotion) {
            onDismiss()
        } else {
            scope.launch {
                runCatching { sheetState.hide() }
                onDismiss()
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .animateContentSize(animationSpec = AladMotion.sheetContentSizeSpec(motionPolicy))
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.audio_mixer),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = dismissAnimated,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AudioMixerCard(
                dubbingVol = dubbingVol,
                isDubbingMuted = isDubbingMuted,
                originalVol = originalVol,
                isOriginalMuted = isOriginalMuted,
                lockOriginalFloor = lockOriginalFloor,
                onDubbingVolChange = onDubbingVolChange,
                onToggleDubbingMute = onToggleDubbingMute,
                onOriginalVolChange = onOriginalVolChange,
                onToggleOriginalMute = onToggleOriginalMute
            )

            // 3B live hot-toggles: STRICTLY inside LiveMixerBottomSheet (never on Idle MainScreen)
            val editorial = LocalEditorialColors.current
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, editorial.outlineHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val gtcrnTitle = stringResource(R.string.input_bgm_filter_title)
                    Row(
                        modifier = Modifier
                            .testTag(AladTestTags.INPUT_BGM_FILTER_SWITCH)
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .toggleable(
                                value = inputBgmFilterEnabled,
                                role = Role.Switch,
                                onValueChange = onToggleInputBgmFilter
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = gtcrnTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.input_bgm_filter_short_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(checked = inputBgmFilterEnabled, onCheckedChange = null)
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    val eqTitle = stringResource(R.string.voice_clarity_eq_title)
                    Row(
                        modifier = Modifier
                            .testTag(AladTestTags.VOICE_CLARITY_EQ_SWITCH)
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .toggleable(
                                value = voiceClarityEqEnabled,
                                role = Role.Switch,
                                onValueChange = onToggleVoiceClarityEq
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = eqTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.voice_clarity_eq_short_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(checked = voiceClarityEqEnabled, onCheckedChange = null)
                    }
                }
            }
        }
    }
}
