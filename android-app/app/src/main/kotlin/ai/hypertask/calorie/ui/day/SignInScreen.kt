package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.SignInStatus
import ai.hypertask.calorie.ui.theme.CardSurface
import ai.hypertask.calorie.ui.theme.Danger
import ai.hypertask.calorie.ui.theme.DangerSoft
import ai.hypertask.calorie.ui.theme.Dimens
import ai.hypertask.calorie.ui.theme.Hairline
import ai.hypertask.calorie.ui.theme.InkMuted
import ai.hypertask.calorie.ui.theme.entrance
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation

/** Email and password, an error banner when the Worker refuses, and a busy button while it thinks. */
@Composable
fun SignInScreen(
    status: SignInStatus,
    onSignIn: (email: String, password: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val submitting = status == SignInStatus.Submitting
    Box(
        modifier = modifier.fillMaxSize().imePadding().padding(Dimens.ScreenPadding),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(Dimens.CardRadius),
            color = CardSurface,
            border = BorderStroke(Dimens.Hairline, Hairline),
            modifier = Modifier.widthIn(max = Dimens.FormWidth).fillMaxWidth().entrance(),
        ) {
            Column(
                modifier = Modifier.padding(Dimens.Xl),
                verticalArrangement = Arrangement.spacedBy(Dimens.Md),
            ) {
                Text("Calorie Tracker", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Sign in to see what you ate today.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkMuted,
                )
                if (status is SignInStatus.Refused) ErrorBanner(status.failure)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    enabled = !submitting,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().testTag("signin_email"),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    enabled = !submitting,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().testTag("signin_password"),
                )
                Button(
                    onClick = { onSignIn(email, password) },
                    enabled = !submitting && email.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().testTag("signin_submit"),
                ) {
                    if (submitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(Dimens.ButtonProgress),
                            color = CardSurface,
                            strokeWidth = Dimens.ProgressStroke,
                        )
                    } else {
                        Text("Sign in")
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(failure: LoadFailure) {
    Text(
        text = failure.message(),
        style = MaterialTheme.typography.bodyMedium,
        color = Danger,
        modifier =
            Modifier
                .fillMaxWidth()
                .background(DangerSoft, RoundedCornerShape(Dimens.BadgeRadius))
                .padding(Dimens.Md)
                .testTag("signin_error"),
    )
}
