package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.domain.DayIntent
import ai.hypertask.calorie.domain.Kcal
import ai.hypertask.calorie.domain.MealRow
import ai.hypertask.calorie.domain.SheetState
import ai.hypertask.calorie.ui.theme.CardSurface
import ai.hypertask.calorie.ui.theme.Danger
import ai.hypertask.calorie.ui.theme.Dimens
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType

private const val KCAL_DIGITS = 5

/**
 * The Material 3 bottom sheet for adding food and editing an entry. It drags down to dismiss, and
 * when a save closes it, it slides away instead of vanishing.
 */
@Composable
fun EntrySheet(
    sheet: SheetState,
    saving: Boolean,
    onIntent: (DayIntent) -> Unit,
) {
    val modal = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var shown by remember { mutableStateOf<SheetState>(SheetState.Closed) }
    LaunchedEffect(sheet) {
        if (sheet == SheetState.Closed && shown != SheetState.Closed) modal.hide()
        shown = sheet
    }
    val current = shown
    if (current != SheetState.Closed) {
        ModalBottomSheet(
            onDismissRequest = { onIntent(DayIntent.CloseSheet) },
            sheetState = modal,
            containerColor = CardSurface,
        ) {
            EntryForm(sheet = current, saving = saving, onIntent = onIntent)
        }
    }
}

@Composable
private fun EntryForm(
    sheet: SheetState,
    saving: Boolean,
    onIntent: (DayIntent) -> Unit,
) {
    val editing: MealRow? = (sheet as? SheetState.Edit)?.entry
    var name by remember(sheet) { mutableStateOf(editing?.name.orEmpty()) }
    var kcalText by remember(sheet) { mutableStateOf(editing?.kcal?.value?.toString().orEmpty()) }
    var portion by remember(sheet) { mutableStateOf(editing?.portion.orEmpty()) }
    val kcal = kcalText.toIntOrNull()?.let(Kcal::ofOrNull)
    val submit = {
        if (kcal != null) {
            val intent =
                if (editing == null) {
                    DayIntent.AddEntry(name, kcal, portion)
                } else {
                    DayIntent.EditEntry(editing.id, name, kcal, portion)
                }
            onIntent(intent)
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Xl).padding(bottom = Dimens.SheetBottomPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.Md),
    ) {
        Text(if (editing == null) "Add food" else "Edit entry", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Food") },
            placeholder = { Text("Porridge with banana") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("sheet_food"),
        )
        OutlinedTextField(
            value = kcalText,
            onValueChange = { typed -> kcalText = typed.filter(Char::isDigit).take(KCAL_DIGITS) },
            label = { Text("Calories") },
            placeholder = { Text("310") },
            singleLine = true,
            isError = kcalText.isNotEmpty() && kcal == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("sheet_kcal"),
        )
        OutlinedTextField(
            value = portion,
            onValueChange = { portion = it },
            label = { Text("Portion (optional)") },
            placeholder = { Text("1 bowl") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("sheet_portion"),
        )
        Button(
            onClick = submit,
            enabled = !saving && name.isNotBlank() && kcal != null,
            modifier = Modifier.fillMaxWidth().testTag("sheet_submit"),
        ) {
            Text(if (editing == null) "Add to log" else "Save entry")
        }
        if (editing != null) {
            TextButton(
                onClick = { onIntent(DayIntent.DeleteEntry(editing)) },
                enabled = !saving,
                colors = ButtonDefaults.textButtonColors(contentColor = Danger),
                modifier = Modifier.fillMaxWidth().testTag("sheet_delete"),
            ) {
                Text("Delete entry")
            }
        }
    }
}
