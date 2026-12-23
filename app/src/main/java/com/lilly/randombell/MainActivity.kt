package com.lilly.randombell

import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {

    private lateinit var emptyState: android.widget.TextView
    private lateinit var searchInput: TextInputEditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        emptyState = findViewById(R.id.emptyState)
        searchInput = findViewById(R.id.searchInput)

        val tabs = findViewById<TabLayout>(R.id.mainTabs)
        tabs.addTab(tabs.newTab().setText(R.string.tab_ringtone))
        tabs.addTab(tabs.newTab().setText(R.string.tab_notification))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                emptyState.setText(
                    if (tab.position == 0) {
                        R.string.empty_ringtone
                    } else {
                        R.string.empty_notification
                    }
                )
                searchInput.text?.clear()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        findViewById<View>(R.id.menuButton).setOnClickListener(::showMainMenu)
        findViewById<View>(R.id.addButton).setOnClickListener(::showAddMenu)

        findViewById<View>(R.id.previousButton).setOnClickListener {
            showNotReadyMessage(R.string.feature_player_pending)
        }
        findViewById<View>(R.id.playButton).setOnClickListener {
            showNotReadyMessage(R.string.feature_player_pending)
        }
        findViewById<View>(R.id.nextButton).setOnClickListener {
            showNotReadyMessage(R.string.feature_player_pending)
        }
    }

    private fun showMainMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(getString(R.string.menu_permissions))
            menu.add(getString(R.string.menu_history))
            menu.add(getString(R.string.menu_settings))
            setOnMenuItemClickListener {
                showNotReadyMessage(R.string.feature_pending)
                true
            }
            show()
        }
    }

    private fun showAddMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(getString(R.string.add_folder))
            menu.add(getString(R.string.add_music))
            setOnMenuItemClickListener {
                showNotReadyMessage(R.string.feature_import_pending)
                true
            }
            show()
        }
    }

    private fun showNotReadyMessage(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }
}
