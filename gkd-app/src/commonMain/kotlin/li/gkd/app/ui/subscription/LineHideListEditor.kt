package li.gkd.app.ui.subscription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import li.gkd.app.subscription.ParameterizedRules
import li.gkd.app.subscription.RuleParameter
import li.songe.json5.Json5

internal fun parameterDraft(text: String): JsonObject? = runCatching {
    val obj = Json5.parseToJsonElement(text) as? JsonObject ?: return null
    if (ParameterizedRules.readParameters(obj["parameters"]).isNullOrEmpty()) null else obj
}.getOrNull()

@Composable
internal fun ParameterizedRuleSettings(source: JsonObject, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val params = ParameterizedRules.readParameters(source["parameters"]).orEmpty()
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Rule settings", style = MaterialTheme.typography.titleLarge)
        Text("Edit the values below. Use Edit rule to change selectors, actions or parameter definitions.", style = MaterialTheme.typography.bodyMedium)
        params.forEach { (key, parameter) ->
            ParameterField(key, parameter) { edited -> onChange(ParameterizedRules.update(source,key,edited)) }
        }
    }
}

@Composable
private fun ParameterField(key: String, parameter: RuleParameter, onChange: (RuleParameter) -> Unit) {
    var value by remember(key) { mutableStateOf(if(parameter.type == "stringList") parameter.values.joinToString("\n") else parameter.value.orEmpty()) }
    val list = parameter.type == "stringList"
    OutlinedTextField(
        value = value,
        onValueChange = {
            value = it
            onChange(if(list) parameter.copy(values=it.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()) else parameter.copy(value=it))
        },
        label = { Text(parameter.label ?: key) },
        supportingText = if(list) {{ Text("One exact value per line · " + parameter.values.size + " items") }} else null,
        singleLine = !list,
        minLines = if(list) 4 else 1,
        modifier = Modifier.fillMaxWidth(),
    )
}
