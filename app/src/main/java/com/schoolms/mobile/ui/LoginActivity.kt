package com.schoolms.mobile.ui

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.schoolms.mobile.R
import com.schoolms.mobile.data.Role
import com.schoolms.mobile.data.SchoolRepository
import com.schoolms.mobile.data.SessionManager

class LoginActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SessionManager.restoreSessionFromCache()) {
            startActivity(Intent(this, MainDashboardActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_login)

        val roleDropdown = findViewById<MaterialAutoCompleteTextView>(R.id.roleDropdown)
        val usernameInput = findViewById<TextInputEditText>(R.id.usernameInput)
        val passwordInput = findViewById<TextInputEditText>(R.id.passwordInput)
        val loginButton = findViewById<MaterialButton>(R.id.loginButton)
        val registerButton = findViewById<MaterialButton>(R.id.registerButton)

        val roles = resources.getStringArray(R.array.roles)
        roleDropdown.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, roles))
        roleDropdown.setText(roles.first(), false)
        roleDropdown.setOnClickListener { roleDropdown.showDropDown() }
        roleDropdown.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) roleDropdown.showDropDown()
        }
        registerButton.setOnClickListener {
            startActivity(Intent(this, RegistrationActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.forgotPasswordButton).setOnClickListener {
            showForgotPasswordDialog()
        }
        animateContentEntrance(
            findViewById(R.id.loginHeroCard),
            findViewById(R.id.loginFormCard),
            roleDropdown,
            usernameInput,
            passwordInput,
            loginButton,
            registerButton,
            findViewById(R.id.forgotPasswordButton)
        )

        loginButton.setOnClickListener {
            val role = Role.fromLabel(roleDropdown.text.toString())
            val username = usernameInput.text?.toString().orEmpty().trim()
            val password = passwordInput.text?.toString().orEmpty()

            if (username.isBlank() || password.isBlank()) {
                Toast.makeText(this, "Enter username and password", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            loginButton.isEnabled = false
            SessionManager.signIn(role, username, password) { result ->
                runOnUiThread {
                    loginButton.isEnabled = true
                    result.onSuccess {
                        startActivity(Intent(this, MainDashboardActivity::class.java))
                        finish()
                    }.onFailure { error ->
                        Toast.makeText(
                            this,
                            error.message ?: "Login failed. Check Firebase account and user record.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    private fun showForgotPasswordDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }

        val roleInput = MaterialAutoCompleteTextView(this).apply {
            hint = "Role"
            setAdapter(ArrayAdapter(this@LoginActivity, android.R.layout.simple_list_item_1, listOf("student", "teacher")))
            setText("student", false)
        }
        val roleLayout = TextInputLayout(this).apply {
            hint = "Role"
            addView(roleInput)
        }
        val usernameInput = TextInputEditText(this).apply { hint = "Username" }
        val contactInput = TextInputEditText(this).apply { hint = "Registered mobile or guardian contact" }
        val newPasswordInput = TextInputEditText(this).apply {
            hint = "New password"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val confirmPasswordInput = TextInputEditText(this).apply {
            hint = "Confirm new password"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

        listOf(roleLayout, usernameInput, contactInput, newPasswordInput, confirmPasswordInput).forEach(container::addView)

        AlertDialog.Builder(this)
            .setTitle("Forgot password")
            .setMessage("Your student or teacher record stays safe. Verify your contact and set a new password.")
            .setView(container)
            .setPositiveButton("Reset") { _, _ ->
                val role = Role.fromLabel(roleInput.text.toString())
                if (role == Role.ADMIN) {
                    Toast.makeText(this, "Admin password reset is not available here", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val username = usernameInput.text?.toString().orEmpty().trim()
                val contact = contactInput.text?.toString().orEmpty().trim()
                val newPassword = newPasswordInput.text?.toString().orEmpty()
                val confirmPassword = confirmPasswordInput.text?.toString().orEmpty()
                if (newPassword.length < 6 || newPassword != confirmPassword) {
                    Toast.makeText(this, "Passwords must match and be at least 6 characters", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val success = SchoolRepository.resetPasswordForAccount(username, role, contact, newPassword)
                Toast.makeText(
                    this,
                    if (success) "Password updated. You can log in with the new password." else "Unable to verify account details.",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
