package com.originhooks.app.ui.miuix

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults as MaterialButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.originhooks.app.diagnostics.FeatureScopeCatalog
import com.originhooks.app.model.AppUiStyle
import com.originhooks.app.model.FeatureRegistry
import com.originhooks.app.model.FeatureRuntimeState
import com.originhooks.app.ui.AppStrings
import com.originhooks.app.ui.LocalAppStrings
import com.originhooks.app.ui.theme.LocalUiStyle
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val REBOOT_REQUIRED_FEATURE_IDS = setOf(
    FeatureRegistry.FEATURE_UNLOCK_CN_GMS,
    FeatureRegistry.FEATURE_CIRCLE_TO_SEARCH,
    FeatureRegistry.FEATURE_FCM_FIX,
    FeatureRegistry.FEATURE_KEEP_ACCESSIBILITY,
    FeatureRegistry.FEATURE_MULTI_FREEFORM,
    FeatureRegistry.FEATURE_ATOM_WORKBENCH,
    FeatureRegistry.FEATURE_STRONGAUTH_TIMEOUT,
    FeatureRegistry.FEATURE_FORCE_FREEFORM_ALL,
    FeatureRegistry.FEATURE_RECENTS_STEALTH,
    FeatureRegistry.FEATURE_UNIVERSAL_BADGE,
    FeatureRegistry.FEATURE_MULTI_AUDIO_FOCUS,
    FeatureRegistry.FEATURE_FLASH_NOTIF,
)

internal data class PendingApplyAction(
    val key: String,
    val title: String,
    val packages: List<String>,
    val featureIds: Set<String>,
    val featureTitles: List<String>,
) {
    val isReboot: Boolean get() = packages.isEmpty()
}

internal fun planPendingApplyActions(
    features: List<FeatureRuntimeState>,
    pendingIds: Set<String>,
    grantedScopes: Set<String>,
    strings: AppStrings,
): List<PendingApplyAction> {
    if (pendingIds.isEmpty()) return emptyList()
    data class Group(
        val packages: List<String>,
        val isReboot: Boolean,
        val featureIds: MutableSet<String> = LinkedHashSet(),
        val featureTitles: MutableList<String> = mutableListOf(),
    )

    val groups = LinkedHashMap<String, Group>()
    for (runtime in features) {
        val f = runtime.feature
        if (f.id !in pendingIds) continue
        val spec = FeatureScopeCatalog.specFor(f.id, f.targetPackage)
        var needsReboot = f.id in REBOOT_REQUIRED_FEATURE_IDS
        val packages = LinkedHashSet<String>()
        for (raw in spec.requiredScopes) {
            if (raw == FeatureRegistry.PKG_SYSTEM || raw == "android") {
                needsReboot = true
                continue
            }
            val normalized = normalizeForceStopPackage(raw)
            if (normalized != null) {
                packages.add(normalized)
            } else {
                needsReboot = true
            }
        }
        for (opt in spec.optionalScopes) {
            if (opt == FeatureRegistry.PKG_SYSTEM || opt == "android") continue
            if (!FeatureScopeCatalog.isScopeGranted(opt, grantedScopes)) continue
            normalizeForceStopPackage(opt)?.let { packages.add(it) }
        }
        if (!needsReboot && packages.isEmpty()) needsReboot = true
        val key = if (needsReboot) "reboot" else packages.sorted().joinToString(",")
        val group = groups.getOrPut(key) {
            Group(
                packages = if (needsReboot) emptyList() else packages.sorted(),
                isReboot = needsReboot,
            )
        }
        group.featureIds.add(f.id)
        val title = f.titleProvider(strings)
        if (title !in group.featureTitles) group.featureTitles.add(title)
    }

    return groups.map { (key, group) ->
        val actionTitle = if (group.isReboot) {
            strings.homePendingApplyReboot
        } else {
            val names = group.packages.joinToString(", ") { friendlyPackageLabel(it, strings) }
            strings.homePendingApplyRestartFmt.format(names)
        }
        PendingApplyAction(
            key = key,
            title = actionTitle,
            packages = group.packages,
            featureIds = group.featureIds,
            featureTitles = group.featureTitles,
        )
    }.sortedWith(compareBy<PendingApplyAction> { !it.isReboot }.thenByDescending { it.featureTitles.size })
}

@Composable
fun PendingApplyCard(
    features: List<FeatureRuntimeState>,
    pendingIds: Set<String>,
    grantedScopes: Set<String>,
    onForceStopPackages: (List<String>, Set<String>) -> Unit,
) {
    val strings = LocalAppStrings.current
    val actions = remember(features, pendingIds, grantedScopes, strings) {
        planPendingApplyActions(features, pendingIds, grantedScopes, strings)
    }
    if (actions.isEmpty()) return
    val visiblePendingCount = actions.sumOf { it.featureIds.size }
    val isMaterial = LocalUiStyle.current == AppUiStyle.MATERIAL
    var showRebootDialog by remember { mutableStateOf(false) }

    val titleColor = if (isMaterial) MaterialTheme.colorScheme.onTertiaryContainer else MiuixTheme.colorScheme.onSurface
    val bodyColor = if (isMaterial) {
        MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.82f)
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    val accent = if (isMaterial) MaterialTheme.colorScheme.primary else MiuixTheme.colorScheme.primary

    if (isMaterial) {
        MaterialSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                MaterialText(
                    text = strings.homePendingApplyTitle,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                )
                Spacer(Modifier.height(2.dp))
                MaterialText(
                    text = strings.homePendingApplySubtitleFmt.format(visiblePendingCount),
                    fontSize = 12.sp,
                    color = bodyColor,
                )
                actions.forEach { action ->
                    Spacer(Modifier.height(10.dp))
                    MaterialText(
                        text = action.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = accent,
                    )
                    MaterialText(
                        text = action.featureTitles.joinToString(" · "),
                        fontSize = 12.sp,
                        color = bodyColor,
                    )
                    MaterialTextButton(
                        onClick = {
                            if (action.isReboot) showRebootDialog = true
                            else onForceStopPackages(action.packages, action.featureIds)
                        },
                        colors = MaterialButtonDefaults.textButtonColors(contentColor = accent),
                    ) {
                        MaterialText(
                            text = if (action.isReboot) strings.homePendingApplyRebootAction else strings.homePendingApplyRestartAction,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    } else {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    text = strings.homePendingApplyTitle,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = strings.homePendingApplySubtitleFmt.format(visiblePendingCount),
                    style = MiuixTheme.textStyles.footnote1,
                    color = bodyColor,
                )
                actions.forEach { action ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = action.title,
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Medium,
                        color = accent,
                    )
                    Text(
                        text = action.featureTitles.joinToString(" · "),
                        style = MiuixTheme.textStyles.footnote1,
                        color = bodyColor,
                    )
                    TextButton(
                        text = if (action.isReboot) strings.homePendingApplyRebootAction else strings.homePendingApplyRestartAction,
                        onClick = {
                            if (action.isReboot) showRebootDialog = true
                            else onForceStopPackages(action.packages, action.featureIds)
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            }
        }
    }

    if (showRebootDialog) {
        SoftRebootJokeDialog(show = true, onDismiss = { showRebootDialog = false })
    }
}
