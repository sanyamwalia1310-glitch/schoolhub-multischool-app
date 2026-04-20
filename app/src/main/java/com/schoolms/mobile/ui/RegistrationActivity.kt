package com.schoolms.mobile.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.textfield.TextInputEditText
import com.schoolms.mobile.R
import com.schoolms.mobile.data.Role
import com.schoolms.mobile.data.SchoolRepository
import com.schoolms.mobile.data.SessionManager

class RegistrationActivity : BaseActivity() {
    private var registrationInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_registration)

        setupToolbar(findViewById<MaterialToolbar>(R.id.toolbar), getString(R.string.register))

        val roleDropdown = findViewById<MaterialAutoCompleteTextView>(R.id.roleDropdown)
        val usernameInput = findViewById<TextInputEditText>(R.id.usernameInput)
        val fullNameInput = findViewById<TextInputEditText>(R.id.fullNameInput)
        val passwordInput = findViewById<TextInputEditText>(R.id.passwordInput)
        val confirmPasswordInput = findViewById<TextInputEditText>(R.id.confirmPasswordInput)
        val classInfoInput = findViewById<MaterialAutoCompleteTextView>(R.id.classInfoInput)
        val classInfoLayout = findViewById<TextInputLayout>(R.id.classInfoLayout)
        val rollInput = findViewById<TextInputEditText>(R.id.rollInput)
        val guardianInput = findViewById<TextInputEditText>(R.id.guardianInput)
        val notesInput = findViewById<TextInputEditText>(R.id.notesInput)
        val rollLayout = findViewById<TextInputLayout>(R.id.rollLayout)
        val guardianLayout = findViewById<TextInputLayout>(R.id.guardianLayout)
        val notesLayout = findViewById<TextInputLayout>(R.id.notesLayout)
        val registerButton = findViewById<MaterialButton>(R.id.registerAccountButton)
        val progressContainer = findViewById<LinearLayout>(R.id.registerProgressContainer)

        val roles = listOf("Student", "Teacher")
        roleDropdown.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, roles))
        roleDropdown.setText(roles.first(), false)
        classInfoInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, SchoolRepository.availableClasses()))
        classInfoInput.setOnClickListener { classInfoInput.showDropDown() }
        classInfoInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) classInfoInput.showDropDown()
        }
        roleDropdown.setOnItemClickListener { _, _, _, _ ->
            bindRoleUi(
                Role.fromLabel(roleDropdown.text.toString()),
                classInfoLayout,
                classInfoInput,
                rollLayout,
                guardianLayout,
                notesLayout
            )
        }
        bindRoleUi(Role.STUDENT, classInfoLayout, classInfoInput, rollLayout, guardianLayout, notesLayout)

        registerButton.setOnClickListener {
            if (registrationInProgress) return@setOnClickListener
            val role = Role.fromLabel(roleDropdown.text.toString())
            val password = passwordInput.text?.toString().orEmpty()
            val confirm = confirmPasswordInput.text?.toString().orEmpty()
            if (password != confirm) {
                Toast.makeText(this, "Passwords do not match", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            registrationInProgress = true
            registerButton.isEnabled = false
            progressContainer.visibility = View.VISIBLE
            SessionManager.registerRoleAccount(
                role = role,
                username = usernameInput.text?.toString().orEmpty(),
                password = password,
                fullName = fullNameInput.text?.toString().orEmpty(),
                className = classInfoInput.text?.toString().orEmpty(),
                subject = "",
                rollNumber = rollInput.text?.toString().orEmpty(),
                guardianContact = guardianInput.text?.toString().orEmpty(),
                notes = notesInput.text?.toString().orEmpty(),
                approved = false,
                autoLogin = false
            ) { result ->
                runOnUiThread {
                    registrationInProgress = false
                    registerButton.isEnabled = true
                    progressContainer.visibility = View.GONE
                    result.onSuccess {
                        Toast.makeText(this, "Registration submitted. Wait for admin approval, then log in.", Toast.LENGTH_LONG).show()
                        startActivity(Intent(this, LoginActivity::class.java))
                        finish()
                    }.onFailure { error ->
                        Toast.makeText(this, error.message ?: "Registration failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun bindRoleUi(
        role: Role,
        classInfoLayout: TextInputLayout,
        classInfoInput: MaterialAutoCompleteTextView,
        rollLayout: View,
        guardianLayout: View,
        notesLayout: View
    ) {
        val isTeacher = role == Role.TEACHER
        classInfoLayout.hint = if (isTeacher) "Assigned class (optional)" else "Class"
        if (!isTeacher && classInfoInput.text.isNullOrBlank()) {
            SchoolRepository.availableClasses().firstOrNull()?.let { classInfoInput.setText(it, false) }
        }
        if (isTeacher && classInfoInput.text?.toString().orEmpty().isBlank()) {
            classInfoInput.setText("", false)
        }
        rollLayout.visibility = if (isTeacher) View.GONE else View.VISIBLE
        guardianLayout.visibility = if (isTeacher) View.GONE else View.VISIBLE
        notesLayout.visibility = if (isTeacher) View.GONE else View.VISIBLE
    }
}
