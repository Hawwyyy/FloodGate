package com.example.floodgate.data.auth

import androidx.annotation.StringRes
import com.example.floodgate.R
import com.example.floodgate.ui.auth.SignInCredentials
import com.example.floodgate.ui.auth.SignUpCredentials
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.auth.UserProfileChangeRequest

data class AuthenticatedUser(
    val uid: String,
    val email: String
)

enum class AuthServiceError(@StringRes val messageRes: Int) {
    ACCOUNT_EXISTS(R.string.error_account_exists),
    INCORRECT_CREDENTIALS(R.string.error_incorrect_credentials),
    NETWORK(R.string.error_network),
    TOO_MANY_REQUESTS(R.string.error_too_many_requests),
    DATABASE_NOT_CONFIGURED(R.string.error_database_not_configured),
    PROFILE_SAVE_FAILED(R.string.error_profile_save_failed),
    REGISTRATION_FAILED(R.string.error_registration_failed),
    ROLE_SAVE_FAILED(R.string.error_role_save_failed),
    SIGN_IN_FAILED(R.string.error_sign_in_failed)
}

sealed interface RegistrationResult {
    data class Success(val uid: String) : RegistrationResult
    data class Failure(val error: AuthServiceError) : RegistrationResult
}

sealed interface SignInResult {
    data class Success(val user: AuthenticatedUser) : SignInResult
    data class Failure(val error: AuthServiceError) : SignInResult
}

class FirebaseAuthRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) : AuthRepository {
    private var operationInProgress = false

    override val currentUser: AuthenticatedUser?
        get() = auth.currentUser?.let(::toAuthenticatedUser)

    override fun register(
        credentials: SignUpCredentials,
        onResult: (RegistrationResult) -> Unit
    ) {
        if (operationInProgress) return
        operationInProgress = true

        auth.createUserWithEmailAndPassword(credentials.email, credentials.password)
            .addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    finishRegistration(
                        RegistrationResult.Failure(mapRegistrationError(task.exception)),
                        onResult
                    )
                    return@addOnCompleteListener
                }

                val user = task.result?.user
                if (user == null) {
                    finishRegistration(
                        RegistrationResult.Failure(AuthServiceError.REGISTRATION_FAILED),
                        onResult
                    )
                    return@addOnCompleteListener
                }

                saveProfile(user, credentials, onResult)
            }
    }

    override fun signIn(
        credentials: SignInCredentials,
        onResult: (SignInResult) -> Unit
    ) {
        if (operationInProgress) return
        operationInProgress = true

        auth.signInWithEmailAndPassword(credentials.email, credentials.password)
            .addOnCompleteListener { task ->
                operationInProgress = false

                if (!task.isSuccessful) {
                    onResult(SignInResult.Failure(mapSignInError(task.exception)))
                    return@addOnCompleteListener
                }

                val user = task.result?.user
                if (user != null) {
                    onResult(SignInResult.Success(toAuthenticatedUser(user)))
                } else {
                    onResult(SignInResult.Failure(AuthServiceError.SIGN_IN_FAILED))
                }
            }
    }

    override fun signOut() {
        auth.signOut()
    }

    private fun saveProfile(
        user: FirebaseUser,
        credentials: SignUpCredentials,
        onResult: (RegistrationResult) -> Unit
    ) {
        val database = try {
            FirebaseDatabase.getInstance()
        } catch (_: RuntimeException) {
            rollbackCreatedUser(
                user = user,
                error = AuthServiceError.DATABASE_NOT_CONFIGURED,
                onResult = onResult
            )
            return
        }

        // Every new account is a Home Owner: write userRoles/{uid} = admin straight away. The rules allow this once,
        // for the account itself, and never for @floodgate.local machine accounts. If it fails, the Auth account is
        // removed again so no account is left signed in without a role.
        database.reference.child("userRoles").child(user.uid).setValue(mapOf("role" to "admin")).addOnCompleteListener { roleWrite ->
            if (!roleWrite.isSuccessful) {
                rollbackCreatedUser(user, if (roleWrite.exception is FirebaseNetworkException ||
                    roleWrite.exception?.message?.contains("network", true) == true) AuthServiceError.NETWORK
                    else AuthServiceError.ROLE_SAVE_FAILED, onResult)
                return@addOnCompleteListener
            }
            // The name goes on the Auth profile (best effort); the database keeps no profile node.
            user.updateProfile(UserProfileChangeRequest.Builder()
                .setDisplayName("${credentials.firstName} ${credentials.lastName}".trim()).build())
            // Stay signed in: sign-up goes straight into the app.
            finishRegistration(RegistrationResult.Success(user.uid), onResult)
        }
    }

    private fun rollbackCreatedUser(
        user: FirebaseUser,
        error: AuthServiceError,
        onResult: (RegistrationResult) -> Unit
    ) {
        // Deleting the partially-created Auth account is best-effort cleanup. Never wait
        // for that network request to finish: a stalled delete previously left Sign Up in
        // its loading state forever when Realtime Database was unavailable.
        try {
            user.delete()
        } catch (_: RuntimeException) {
            // The original profile error is the useful result for the UI.
        }
        auth.signOut()
        finishRegistration(RegistrationResult.Failure(error), onResult)
    }

    private fun finishRegistration(
        result: RegistrationResult,
        onResult: (RegistrationResult) -> Unit
    ) {
        operationInProgress = false
        onResult(result)
    }

    private fun mapRegistrationError(exception: Exception?): AuthServiceError = when (exception) {
        is FirebaseAuthUserCollisionException -> AuthServiceError.ACCOUNT_EXISTS
        is FirebaseAuthWeakPasswordException -> AuthServiceError.REGISTRATION_FAILED
        is FirebaseNetworkException -> AuthServiceError.NETWORK
        is FirebaseTooManyRequestsException -> AuthServiceError.TOO_MANY_REQUESTS
        else -> AuthServiceError.REGISTRATION_FAILED
    }

    private fun mapSignInError(exception: Exception?): AuthServiceError = when (exception) {
        is FirebaseAuthInvalidCredentialsException,
        is FirebaseAuthInvalidUserException -> AuthServiceError.INCORRECT_CREDENTIALS
        is FirebaseNetworkException -> AuthServiceError.NETWORK
        is FirebaseTooManyRequestsException -> AuthServiceError.TOO_MANY_REQUESTS
        is FirebaseAuthException -> AuthServiceError.INCORRECT_CREDENTIALS
        else -> AuthServiceError.SIGN_IN_FAILED
    }

    private fun toAuthenticatedUser(user: FirebaseUser): AuthenticatedUser = AuthenticatedUser(
        uid = user.uid,
        email = user.email.orEmpty()
    )
}
