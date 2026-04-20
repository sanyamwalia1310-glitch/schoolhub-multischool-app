package com.schoolms.mobile.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.schoolms.mobile.firebase.MessagingTopics

object SessionManager {
    private const val SESSION_PREFS = "schoolhub_session"
    private const val KEY_USERNAME = "username"
    private const val KEY_ROLE = "role"
    private lateinit var appContext: Context

    var currentUser: User? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        currentUser = null
    }

    fun logout() {
        MessagingTopics.refreshUserTopics(null)
        runCatching { FirebaseAuth.getInstance().signOut() }
        currentUser = null
        prefs().edit().clear().apply()
    }

    fun signIn(
        role: Role,
        username: String,
        password: String,
        onResult: (Result<User>) -> Unit
    ) {
        val normalizedUsername = username.trim()
        val normalizedPassword = password.trim()
        if (normalizedUsername.isBlank() || normalizedPassword.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("Enter username and password.")))
            return
        }

        SchoolRepository.refreshSharedStateOnce { syncSuccess ->
            val cachedCandidate = SchoolRepository.userByUsername(normalizedUsername)

            signInWithFirebase(normalizedUsername, normalizedPassword) { authResult ->
                authResult.onSuccess {
                    resolveApprovedUserAfterSignIn(normalizedUsername, role, 8, onResult)
                }.onFailure { error ->
                    if (cachedCandidate != null &&
                        cachedCandidate.role == role &&
                        cachedCandidate.approved &&
                        cachedCandidate.password == normalizedPassword &&
                        isFirebaseError(error, "ERROR_WRONG_PASSWORD")
                    ) {
                        finishLogin(cachedCandidate, onResult)
                        return@signInWithFirebase
                    }

                    if (cachedCandidate != null && canUseOfflineLogin(syncSuccess, cachedCandidate, normalizedPassword, error)) {
                        finishLogin(cachedCandidate, onResult)
                        return@signInWithFirebase
                    }

                    if (cachedCandidate == null) {
                        onResult(Result.failure(IllegalArgumentException("No account found for this username.")))
                        return@signInWithFirebase
                    }

                    if (cachedCandidate.role != role) {
                        onResult(Result.failure(IllegalArgumentException("This account is not allowed to log in as ${role.name.lowercase()}.")))
                        return@signInWithFirebase
                    }

                    val shouldMigrate = cachedCandidate.password == normalizedPassword
                    if (shouldMigrate && isFirebaseError(error, "ERROR_USER_NOT_FOUND")) {
                        createFirebaseAccount(
                            username = cachedCandidate.username,
                            password = normalizedPassword,
                            preserveCurrentSession = false
                        ) { migrationResult ->
                            migrationResult.onSuccess {
                                finishLogin(cachedCandidate, onResult)
                            }.onFailure { migrationError ->
                                onResult(Result.failure(migrationError))
                            }
                        }
                    } else if (!cachedCandidate.approved) {
                        onResult(Result.failure(IllegalArgumentException("Your account is waiting for admin approval.")))
                    } else {
                        onResult(Result.failure(error))
                    }
                }
            }
        }
    }

    fun registerRoleAccount(
        role: Role,
        username: String,
        password: String,
        fullName: String,
        className: String,
        subject: String,
        rollNumber: String,
        guardianContact: String,
        notes: String,
        approved: Boolean,
        autoLogin: Boolean,
        onResult: (Result<User>) -> Unit
    ) {
        if (role == Role.ADMIN) {
            onResult(Result.failure(IllegalArgumentException("Admin registration is not allowed.")))
            return
        }

        val normalizedUsername = username.trim().lowercase()
        val normalizedPassword = password.trim()
        val normalizedClass = className.trim()
        val normalizedFullName = fullName.trim()

        if (normalizedUsername.isBlank() || normalizedPassword.length < 6 || normalizedFullName.isBlank() || (role == Role.STUDENT && normalizedClass.isBlank())) {
            onResult(Result.failure(IllegalArgumentException("Enter username, full name, and a password of at least 6 characters. Class is required only for students.")))
            return
        }

        SchoolRepository.refreshSharedStateOnce {
            val existingUser = SchoolRepository.userByUsername(normalizedUsername)
            if (existingUser != null) {
                val message = if (existingUser.approved) {
                    "This username is already registered."
                } else {
                    "This username is already registered and waiting for admin approval."
                }
                onResult(Result.failure(IllegalArgumentException(message)))
                return@refreshSharedStateOnce
            }
            if (SchoolRepository.isAccountDeleted(normalizedUsername)) {
                onResult(Result.failure(IllegalArgumentException("This username was removed by admin. Use a new username or ask admin to create a new account.")))
                return@refreshSharedStateOnce
            }

            val preserveExistingSession = !autoLogin && FirebaseAuth.getInstance().currentUser != null
            createFirebaseAccount(
                username = normalizedUsername,
                password = normalizedPassword,
                preserveCurrentSession = preserveExistingSession
            ) { authResult ->
                authResult.onFailure {
                    onResult(Result.failure(it))
                    return@createFirebaseAccount
                }

                val added = when (role) {
                    Role.STUDENT -> SchoolRepository.addStudentProfile(
                        username = normalizedUsername,
                        password = normalizedPassword,
                        fullName = normalizedFullName,
                        className = normalizedClass,
                        rollNumber = rollNumber,
                        guardianContact = guardianContact,
                        notes = notes.ifBlank { "Self registered student account." },
                        approved = approved
                    )
                    Role.TEACHER -> SchoolRepository.addTeacher(
                        username = normalizedUsername,
                        password = normalizedPassword,
                        fullName = normalizedFullName,
                        classNames = normalizedClass.takeIf { it.isNotBlank() }?.let { listOf(it) } ?: emptyList(),
                        subject = subject,
                        approved = approved
                    )
                    Role.ADMIN -> false
                }

                if (!added) {
                    onResult(Result.failure(IllegalArgumentException(validationMessageFor(role, normalizedUsername, normalizedClass, normalizedPassword))))
                    return@createFirebaseAccount
                }

                SchoolRepository.refreshSharedStateOnce {
                    val appUser = SchoolRepository.userByUsername(normalizedUsername)?.sanitized(password = "") ?: run {
                        onResult(Result.failure(IllegalStateException("Unable to prepare account.")))
                        return@refreshSharedStateOnce
                    }

                    if (autoLogin && approved) {
                        finishLogin(appUser, onResult)
                    } else {
                        if (!autoLogin) {
                            runCatching { FirebaseAuth.getInstance().signOut() }
                        }
                        onResult(Result.success(appUser))
                    }
                }
            }
        }
    }

    fun restoreSession(onResult: (Boolean) -> Unit) {
        if (currentUser != null) {
            onResult(true)
            return
        }

        val username = prefs().getString(KEY_USERNAME, null)
        val roleName = prefs().getString(KEY_ROLE, null)
        val role = roleName?.let { saved -> Role.entries.firstOrNull { it.name == saved } }
        if (username.isNullOrBlank() || role == null) {
            onResult(false)
            return
        }

        SchoolRepository.refreshSharedStateOnce { syncSuccess ->
            val restored = SchoolRepository.userByUsername(username)
            if (restored == null || !restored.approved || restored.role != role) {
                logout()
                onResult(false)
            } else if (FirebaseAuth.getInstance().currentUser != null || !syncSuccess) {
                currentUser = restored.sanitized(password = "")
                MessagingTopics.refreshUserTopics(currentUser)
                onResult(true)
            } else {
                currentUser = restored.sanitized(password = "")
                MessagingTopics.refreshUserTopics(currentUser)
                onResult(true)
            }
        }
    }

    fun restoreSessionFromCache(): Boolean {
        if (currentUser != null) return true
        val username = prefs().getString(KEY_USERNAME, null)
        val roleName = prefs().getString(KEY_ROLE, null)
        val role = roleName?.let { saved -> Role.entries.firstOrNull { it.name == saved } } ?: return false
        val restored = username?.let { SchoolRepository.userByUsername(it) } ?: return false
        if (!restored.approved || restored.role != role) return false
        currentUser = restored.sanitized(password = "")
        MessagingTopics.refreshUserTopics(currentUser)
        return true
    }

    fun ensureFirebaseSession(onResult: (Result<Unit>) -> Unit) {
        val user = currentUser
        if (user == null) {
            onResult(Result.failure(IllegalStateException("Login again to continue.")))
            return
        }
        if (FirebaseAuth.getInstance().currentUser != null) {
            onResult(Result.success(Unit))
            return
        }
        val storedUser = SchoolRepository.userByUsername(user.username)
        val password = storedUser?.password.orEmpty()
        if (password.isBlank()) {
            onResult(Result.failure(IllegalStateException("Firebase session expired. Please log in again.")))
            return
        }
        signInWithFirebase(user.username, password) { result ->
            result.onSuccess {
                onResult(Result.success(Unit))
            }.onFailure { error ->
                if (user.password == password && isFirebaseError(error, "ERROR_WRONG_PASSWORD")) {
                    onResult(Result.success(Unit))
                } else {
                    onResult(Result.failure(error))
                }
            }
        }
    }

    fun refreshCurrentUser(): User? {
        val user = currentUser ?: return null
        val restored = SchoolRepository.userByUsername(user.username)?.sanitized(password = "") ?: return currentUser
        currentUser = restored
        MessagingTopics.refreshUserTopics(currentUser)
        return currentUser
    }

    private fun finishLogin(user: User, onResult: (Result<User>) -> Unit) {
        currentUser = user.sanitized(password = "")
        MessagingTopics.refreshUserTopics(currentUser)
        prefs().edit()
            .putString(KEY_USERNAME, user.username)
            .putString(KEY_ROLE, user.role.name)
            .apply()
        onResult(Result.success(currentUser!!))
    }

    private fun resolveApprovedUserAfterSignIn(
        username: String,
        role: Role,
        retriesRemaining: Int,
        onResult: (Result<User>) -> Unit
    ) {
        SchoolRepository.refreshSharedStateOnce {
            val candidate = SchoolRepository.userByUsername(username)
            when {
                candidate != null && candidate.role == role && candidate.approved -> {
                    finishLogin(candidate, onResult)
                }
                retriesRemaining > 0 -> {
                    Handler(Looper.getMainLooper()).postDelayed({
                        resolveApprovedUserAfterSignIn(username, role, retriesRemaining - 1, onResult)
                    }, 1200)
                }
                else -> {
                    val message = when {
                        candidate == null -> "No account found for this username."
                        candidate.role != role -> "This account is not allowed to log in as ${role.name.lowercase()}."
                        else -> "Your account is waiting for admin approval."
                    }
                    runCatching { FirebaseAuth.getInstance().signOut() }
                    onResult(Result.failure(IllegalArgumentException(message)))
                }
            }
        }
    }

    private fun validationMessageFor(role: Role, username: String, className: String, password: String): String {
        return when (role) {
            Role.STUDENT -> when {
                username.isBlank() -> "Enter a student username."
                className.isBlank() -> "Enter class, class head, or other."
                password.length < 6 -> "Student password must be at least 6 characters."
                else -> "Student account could not be created. The username may already exist."
            }
            Role.TEACHER -> when {
                username.isBlank() -> "Enter a teacher username."
                password.length < 6 -> "Teacher password must be at least 6 characters."
                else -> "Teacher account could not be created. The username may already exist."
            }
            Role.ADMIN -> "Admin account creation is not allowed."
        }
    }

    private fun prefs() =
        appContext.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)

    private fun authEmailFor(username: String): String =
        "${username.trim().lowercase()}@cns-paunta.app"

    private fun signInWithFirebase(username: String, password: String, onResult: (Result<Unit>) -> Unit) {
        FirebaseAuth.getInstance()
            .signInWithEmailAndPassword(authEmailFor(username), password)
            .addOnSuccessListener { onResult(Result.success(Unit)) }
            .addOnFailureListener { error ->
                val message = when ((error as? FirebaseAuthException)?.errorCode) {
                    "ERROR_INVALID_CREDENTIAL", "ERROR_WRONG_PASSWORD" -> "Incorrect password."
                    "ERROR_USER_NOT_FOUND" -> "No Firebase login exists for this user yet."
                    else -> error.message ?: "Firebase sign-in failed."
                }
                onResult(Result.failure(IllegalArgumentException(message, error)))
            }
    }

    private fun createFirebaseAccount(
        username: String,
        password: String,
        preserveCurrentSession: Boolean,
        onResult: (Result<Unit>) -> Unit
    ) {
        val email = authEmailFor(username)
        if (preserveCurrentSession) {
            createFirebaseAccountInSecondaryApp(email, password, onResult)
        } else {
            FirebaseAuth.getInstance()
                .createUserWithEmailAndPassword(email, password)
                .addOnSuccessListener { onResult(Result.success(Unit)) }
                .addOnFailureListener { error ->
                    val message = when ((error as? FirebaseAuthException)?.errorCode) {
                        "ERROR_EMAIL_ALREADY_IN_USE" -> "This username is already registered in Firebase Auth."
                        "ERROR_WEAK_PASSWORD" -> "Password must be at least 6 characters."
                        else -> error.message ?: "Unable to create Firebase account."
                    }
                    onResult(Result.failure(IllegalArgumentException(message, error)))
                }
        }
    }

    private fun createFirebaseAccountInSecondaryApp(
        email: String,
        password: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val primaryApp = FirebaseApp.getInstance()
        val secondaryName = "secondary_auth_${System.currentTimeMillis()}"
        val secondaryApp = FirebaseApp.initializeApp(appContext, primaryApp.options, secondaryName)
        val secondaryAuth = FirebaseAuth.getInstance(secondaryApp)
        secondaryAuth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener {
                secondaryAuth.signOut()
                secondaryApp.delete()
                onResult(Result.success(Unit))
            }
            .addOnFailureListener { error ->
                secondaryAuth.signOut()
                secondaryApp.delete()
                val message = when ((error as? FirebaseAuthException)?.errorCode) {
                    "ERROR_EMAIL_ALREADY_IN_USE" -> "This username is already registered in Firebase Auth."
                    "ERROR_WEAK_PASSWORD" -> "Password must be at least 6 characters."
                    else -> error.message ?: "Unable to create Firebase account."
                }
                onResult(Result.failure(IllegalArgumentException(message, error)))
            }
    }

    private fun isFirebaseError(error: Throwable, code: String): Boolean {
        val direct = error as? FirebaseAuthException
        val cause = error.cause as? FirebaseAuthException
        return direct?.errorCode == code || cause?.errorCode == code
    }

    private fun canUseOfflineLogin(
        syncSuccess: Boolean,
        user: User,
        password: String,
        error: Throwable
    ): Boolean {
        if (user.password != password) return false
        return isOfflineFirebaseFailure(error) || !syncSuccess
    }

    private fun isOfflineFirebaseFailure(error: Throwable): Boolean {
        val authCode = (error as? FirebaseAuthException)?.errorCode
            ?: (error.cause as? FirebaseAuthException)?.errorCode
        if (authCode in setOf("ERROR_NETWORK_REQUEST_FAILED", "ERROR_INTERNAL_ERROR")) return true
        return error is FirebaseFirestoreException ||
            error.cause is FirebaseFirestoreException ||
            (error.message?.contains("network", true) == true) ||
            (error.message?.contains("unavailable", true) == true) ||
            (error.cause?.message?.contains("network", true) == true) ||
            (error.cause?.message?.contains("unavailable", true) == true)
    }

    private fun User.sanitized(password: String = this.password): User =
        User(
            username = (username as String?).orEmpty(),
            password = password,
            role = role,
            fullName = (fullName as String?).orEmpty(),
            className = (className as String?).orEmpty(),
            classNames = (classNames as List<String>?).orEmpty().map { (it as String?).orEmpty() }.filter { it.isNotBlank() },
            subject = (subject as String?).orEmpty(),
            approved = approved,
            mobileNumber = (mobileNumber as String?).orEmpty(),
            profileImageUrl = (profileImageUrl as String?).orEmpty(),
            qualification = (qualification as String?).orEmpty(),
            experience = (experience as String?).orEmpty(),
            specialization = (specialization as String?).orEmpty(),
            staffBio = (staffBio as String?).orEmpty()
        )
}
