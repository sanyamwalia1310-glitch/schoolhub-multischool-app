package com.schoolms.mobile.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.schoolms.mobile.R
import com.schoolms.mobile.data.Role
import com.schoolms.mobile.data.SchoolRepository
import com.schoolms.mobile.data.SimpleListItem
import com.schoolms.mobile.data.User
import com.schoolms.mobile.ui.adapter.SimpleListAdapter

class PendingApprovalsActivity : BaseActivity() {
    private lateinit var pendingRecycler: RecyclerView
    private lateinit var emptyStateText: TextView
    private var actionInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLogin(Role.ADMIN)) return
        setContentView(R.layout.activity_info_list)

        setupToolbar(findViewById<MaterialToolbar>(R.id.toolbar), "Pending approvals")
        findViewById<com.google.android.material.button.MaterialButton>(R.id.addItemButton).visibility = android.view.View.GONE
        pendingRecycler = findViewById(R.id.recyclerView)
        emptyStateText = findViewById(R.id.emptyStateText)
        pendingRecycler.layoutManager = LinearLayoutManager(this)
        bind()
    }

    override fun onRepositoryChanged() {
        if (::pendingRecycler.isInitialized) bind()
    }

    private fun bind() {
        val pending = SchoolRepository.pendingUsers()
        emptyStateText.text = "No pending teacher or student approvals right now."
        emptyStateText.visibility = if (pending.isEmpty()) View.VISIBLE else View.GONE
        pendingRecycler.visibility = if (pending.isEmpty()) View.GONE else View.VISIBLE
        pendingRecycler.adapter = SimpleListAdapter(
            pending.map {
                SimpleListItem(it.fullName, "${it.role.name.lowercase().replaceFirstChar(Char::uppercase)} | ${it.className} | ${it.mobileNumber} | ${it.username}", "Pending")
            }
        ) { position ->
            showPendingActionDialog(pending[position])
        }
    }

    private fun showPendingActionDialog(user: User) {
        AlertDialog.Builder(this)
            .setTitle(user.fullName)
            .setMessage("Approve or remove this ${user.role.name.lowercase()} account request?\n\n${user.className}")
            .setPositiveButton("Approve") { _, _ ->
                if (actionInProgress) return@setPositiveButton
                actionInProgress = true
                SchoolRepository.refreshSharedStateOnce {
                    val success = SchoolRepository.approveUser(user.username)
                    runOnUiThread {
                        Toast.makeText(this, if (success) "Account approved" else "Unable to approve account", Toast.LENGTH_SHORT).show()
                        SchoolRepository.refreshSharedStateOnce {
                            runOnUiThread {
                                bind()
                                actionInProgress = false
                            }
                        }
                    }
                }
            }
            .setNeutralButton("Remove") { _, _ ->
                if (actionInProgress) return@setNeutralButton
                actionInProgress = true
                SchoolRepository.refreshSharedStateOnce {
                    val success = when (user.role) {
                        Role.STUDENT -> SchoolRepository.deleteStudent(user.username)
                        Role.TEACHER -> SchoolRepository.deleteTeacher(user.username)
                        Role.ADMIN -> false
                    }
                    runOnUiThread {
                        Toast.makeText(this, if (success) "Account removed" else "Unable to remove account", Toast.LENGTH_SHORT).show()
                        SchoolRepository.refreshSharedStateOnce {
                            runOnUiThread {
                                bind()
                                actionInProgress = false
                            }
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
