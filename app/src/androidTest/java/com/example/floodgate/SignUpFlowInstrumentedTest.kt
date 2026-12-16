package com.example.floodgate

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.floodgate.data.auth.*
import com.example.floodgate.ui.auth.FloodGateAuthApp
import com.example.floodgate.ui.auth.SignInCredentials
import com.example.floodgate.ui.auth.SignUpCredentials
import com.example.floodgate.ui.theme.FloodGateTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Sign-up against a fake auth backend: no real account is created. */
class SignUpFlowInstrumentedTest {
    @get:Rule val ui = createComposeRule()

    private class FakeAuth(val result: RegistrationResult) : AuthRepository {
        override var currentUser: AuthenticatedUser? = null
        val registered = mutableListOf<SignUpCredentials>()
        override fun register(credentials: SignUpCredentials, onResult: (RegistrationResult) -> Unit) {
            registered += credentials
            if (result is RegistrationResult.Success) currentUser = AuthenticatedUser(result.uid, credentials.email)
            onResult(result)
        }
        override fun signIn(credentials: SignInCredentials, onResult: (SignInResult) -> Unit) = Unit
        override fun signOut() { currentUser = null }
    }

    private fun signUp(auth: FakeAuth) {
        ui.setContent { FloodGateTheme { FloodGateAuthApp({}, auth, fleetRepository = FakeFleetRepository().apply {
            set { it.copy(devices = emptyList(), owners = emptyMap()) } }) } }
        ui.onNodeWithText("Sign up").performSemanticsAction(SemanticsActions.OnClick)
        // No role choice any more: every new account is a Home Owner.
        listOf("Viewer", "Operator", "Dashboard role").forEach { ui.onAllNodesWithText(it, substring = true).assertCountEquals(0) }
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        field("First Name").performTextReplacement("Ada")
        field("Last Name").performTextReplacement("Lovelace")
        field("Email Address").performTextReplacement("ada@example.com")
        field("Password").performTextReplacement("Str0ng!pass")
        field("Confirm Password").performTextReplacement("Str0ng!pass")
        ui.onNodeWithText("Sign Up").performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun signUpGoesStraightIntoTheAppWithNoDevices() {
        val auth = FakeAuth(RegistrationResult.Success("new_uid"))
        signUp(auth)
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("home_empty").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("ada@example.com", auth.registered.single().email)
        ui.onNodeWithText("No devices linked to this account yet.").assertExists()
    }

    @Test fun failedRoleWriteStaysOnSignUpWithTheError() {
        val auth = FakeAuth(RegistrationResult.Failure(AuthServiceError.ROLE_SAVE_FAILED))
        signUp(auth)
        ui.onNodeWithText("Your account could not be set up, so it was removed. Please try again.").assertExists()
        ui.onNodeWithTag("home_empty").assertDoesNotExist()
        assertNull(auth.currentUser)
    }
}
