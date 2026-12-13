package li.gkd.app.ui.subscription

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import li.gkd.app.resources.*
import li.gkd.app.ui.MainViewModel
import li.gkd.app.ui.component.GkSubscriptionPageContent
import li.gkd.app.ui.component.autoFocus
import li.gkd.app.ui.navigation.GkEditor
import li.gkd.app.ui.navigation.UpsertRuleGroupRoute
import li.gkd.app.ui.page.EditorSession
import li.gkd.app.ui.platform.LocalUiHost
import li.gkd.app.ui.platform.hideIme
import li.gkd.app.ui.platform.inputInsets
import li.gkd.app.ui.share.LocalDarkTheme
import li.gkd.app.ui.style.getJson5Transformation
import li.gkd.app.ui.style.scaffoldPadding
import org.jetbrains.compose.resources.stringResource

@Composable
fun UpsertRuleGroupPage(
    route: UpsertRuleGroupRoute,
) {
    val host = LocalUiHost.current
    val mainVm = MainViewModel.requireCurrent()
    val vm = viewModel {
        UpsertRuleGroupViewModel(route)
    }
    val draft by vm.draft.collectAsStateWithLifecycle()
    GkSubscriptionPageContent(vm.uiState, mainVm.navigator::pop) { data ->
        val originalText = draft ?: data.initialText
        val missingGroup = vm.isEdit && data.initialGroup == null
        val inputInsets: Modifier = inputInsets()
        val hideGroup = remember(data.initialGroup, vm.appId) { LineHideListEditor.recognize(vm.appId, data.initialGroup) }
        var hideNames by remember(hideGroup) { mutableStateOf(hideGroup?.names?.joinToString("\n").orEmpty()) }
        val text = if (hideGroup != null) LineHideListEditor.generate(hideGroup.group, LineHideListEditor.names(hideNames)) else originalText

        GkEditor(
            EditorSession(
                title =
                    stringResource(if (vm.isEdit) Res.string.rule_edit else Res.string.rule_add),
                hasChanges = { vm.hasTextChanged(text) },
                saveEnabled = text.isNotBlank() && !missingGroup && (hideGroup == null || LineHideListEditor.names(hideNames).isNotEmpty()),
                onSave = { vm.saveRule(text) },
            ),
            onSaved = vm::onSaved,
            navigator = mainVm.navigator,
            hideIme = host::hideIme,
            actions = vm.editorActions,
        ) { paddingValues ->
            if (hideGroup != null) {
                Column(
                    modifier = Modifier.scaffoldPadding(paddingValues).fillMaxSize().then(inputInsets).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Hidden LINE chats", style = MaterialTheme.typography.titleLarge)
                    Text("Enter one exact chat name per line. AutoAndroid generates the Hide rules when you save.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = hideNames,
                        onValueChange = { value ->
                            hideNames = value
                            vm.setDraft(LineHideListEditor.generate(hideGroup.group, LineHideListEditor.names(value)))
                        },
                        label = { Text("Chat names") },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    Text("${LineHideListEditor.names(hideNames).size} chat(s) · exact names only · no messages deleted", style = MaterialTheme.typography.bodySmall)
                }
            } else {
            val textColors =
                TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                )
            Box(modifier = Modifier.scaffoldPadding(paddingValues).fillMaxSize()) {
                CompositionLocalProvider(
                    LocalTextStyle provides MaterialTheme.typography.bodyLarge,
                ) {
                    val modifier =
                        Modifier.autoFocus(immediateFocus = true).fillMaxSize().then(inputInsets)
                    TextField(
                        value = text,
                        onValueChange = vm::setDraft,
                        isError = missingGroup,
                        supportingText =
                            if (missingGroup) {
                                {
                                    Text(
                                        stringResource(
                                            Res.string.subscription_rule_missing_detail,
                                            route.groupKey.toString(),
                                        ),
                                    )
                                }
                            } else null,
                        modifier = modifier,
                        shape = RectangleShape,
                        colors = textColors,
                        visualTransformation = getJson5Transformation(LocalDarkTheme.current),
                        placeholder = {
                            Text(
                                text =
                                    if (vm.isApp) stringResource(Res.string.app_rule_input_hint)
                                    else stringResource(Res.string.global_rule_input_hint),
                            )
                        },
                    )
                }
                if (text.isNotEmpty()) {
                    Text(
                        text = text.length.toString(),
                        modifier =
                            Modifier.padding(8.dp)
                                .align(Alignment.TopEnd)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .padding(horizontal = 2.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            }
        }
    }
}
