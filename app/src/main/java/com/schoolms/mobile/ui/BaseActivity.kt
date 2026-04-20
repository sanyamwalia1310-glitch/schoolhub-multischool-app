package com.schoolms.mobile.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.schoolms.mobile.data.Role
import com.schoolms.mobile.data.SchoolRepository
import com.schoolms.mobile.data.SessionManager

open class BaseActivity : AppCompatActivity() {
    private val repositoryListener = { runOnUiThread { onRepositoryChanged() } }
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    protected fun setupToolbar(toolbar: MaterialToolbar, title: String, showBack: Boolean = true) {
        toolbar.title = title
        if (showBack) {
            toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            toolbar.setNavigationOnClickListener { finish() }
        } else {
            toolbar.navigationIcon = null
        }
    }

    protected fun requireLogin(vararg allowedRoles: Role): Boolean {
        val user = SessionManager.currentUser ?: run {
            if (SessionManager.restoreSessionFromCache()) SessionManager.currentUser else null
        }
        if (user == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return false
        }
        if (allowedRoles.isNotEmpty() && user.role !in allowedRoles) {
            Toast.makeText(this, "Access denied", Toast.LENGTH_SHORT).show()
            finish()
            return false
        }
        return true
    }

    protected fun logoutToLogin() {
        SessionManager.logout()
        startActivity(
            Intent(this, LoginActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        )
        finish()
    }

    protected fun animateContentEntrance(vararg views: View) {
        views.filter { it.visibility == View.VISIBLE }.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = 28f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(260L)
                .setStartDelay(index * 55L)
                .start()
        }
    }

    protected open fun onRepositoryChanged() = Unit

    override fun onStart() {
        super.onStart()
        ensureNotificationPermission()
        SchoolRepository.addChangeListener(repositoryListener)
        if (SessionManager.currentUser != null) {
            SchoolRepository.refreshSharedStateOnce { }
        }
    }

    override fun onStop() {
        SchoolRepository.removeChangeListener(repositoryListener)
        super.onStop()
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
