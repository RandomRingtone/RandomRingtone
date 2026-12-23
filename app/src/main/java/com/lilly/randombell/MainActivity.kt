package com.lilly.randombell

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputEditText
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var emptyState: android.widget.TextView
    private lateinit var searchInput: TextInputEditText
    private lateinit var catalog: AudioCatalog
    private lateinit var musicAdapter: MusicListAdapter

    private var activeTab = AudioTab.RINGTONE
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val folderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) addFolder(uri)
    }

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) addFiles(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        catalog = AudioCatalog(this)
        emptyState = findViewById(R.id.emptyState)
        searchInput = findViewById(R.id.searchInput)

        val recyclerView = findViewById<RecyclerView>(R.id.musicList)
        musicAdapter = MusicListAdapter { trackId, selected ->
            catalog.setTrackSelected(trackId, selected)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = musicAdapter

        val tabs = findViewById<TabLayout>(R.id.mainTabs)
        tabs.addTab(tabs.newTab().setText(R.string.tab_ringtone))
        tabs.addTab(tabs.newTab().setText(R.string.tab_notification))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                activeTab = if (tab.position == 0) AudioTab.RINGTONE else AudioTab.NOTIFICATION
                searchInput.text?.clear()
                refreshList()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        findViewById<View>(R.id.menuButton).setOnClickListener(::showMainMenu)
        findViewById<View>(R.id.addButton).setOnClickListener(::showAddMenu)

        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                musicAdapter.setSearchQuery(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })

        findViewById<View>(R.id.previousButton).setOnClickListener {
            showNotReadyMessage(R.string.feature_player_pending)
        }
        findViewById<View>(R.id.playButton).setOnClickListener {
            showNotReadyMessage(R.string.feature_player_pending)
        }
        findViewById<View>(R.id.nextButton).setOnClickListener {
            showNotReadyMessage(R.string.feature_player_pending)
        }

        refreshList()
    }

    override fun onResume() {
        super.onResume()
        if (::catalog.isInitialized) {
            catalog.validatePersistedGrants(contentResolver.persistedUriPermissions.map { it.uri }.toSet())
            refreshList()
        }
    }

    private fun addFolder(uri: Uri) {
        val folderName = androidx.documentfile.provider.DocumentFile
            .fromTreeUri(this, uri)?.name ?: uri.lastPathSegment ?: getString(R.string.unknown_folder)
        val sourceId = catalog.addSource(
            tab = activeTab,
            uri = uri.toString(),
            displayName = folderName,
            sourceType = AudioCatalog.SOURCE_FOLDER
        )

        val hasReadPermission = try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

        if (!hasReadPermission) {
            catalog.setSourceStatus(sourceId, AudioCatalog.STATUS_NEEDS_PERMISSION)
            refreshList()
            Toast.makeText(this, R.string.folder_permission_failed, Toast.LENGTH_LONG).show()
            return
        }

        catalog.setSourceStatus(sourceId, AudioCatalog.STATUS_SCANNING)
        refreshList()
        ioExecutor.execute {
            catalog.scanFolder(this, sourceId, uri)
            mainHandler.post {
                refreshList()
                Toast.makeText(this, R.string.folder_scan_complete, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun addFiles(uris: List<Uri>) {
        val imported = mutableListOf<Pair<Long, Uri>>()
        for (uri in uris) {
            val granted = try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                true
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }

            val name = catalog.resolveDisplayName(contentResolver, uri)
                ?: uri.lastPathSegment
                ?: getString(R.string.unknown_audio)
            val sourceId = catalog.addSource(
                tab = activeTab,
                uri = uri.toString(),
                displayName = name,
                sourceType = AudioCatalog.SOURCE_FILE,
                status = if (granted) AudioCatalog.STATUS_AVAILABLE else AudioCatalog.STATUS_NEEDS_PERMISSION
            )
            catalog.addPlaceholderTrack(
                sourceId = sourceId,
                uri = uri,
                name = name,
                status = if (granted) AudioCatalog.STATUS_SCANNING else AudioCatalog.STATUS_NEEDS_PERMISSION
            )
            if (granted) imported.add(sourceId to uri)
        }

        ioExecutor.execute {
            imported.forEach { (sourceId, uri) ->
                catalog.importSingleFile(this, sourceId, uri)
            }
            mainHandler.post { refreshList() }
        }
        refreshList()
    }

    private fun refreshList() {
        if (!::catalog.isInitialized) return
        val rows = catalog.loadRows(activeTab)
        musicAdapter.submitRows(rows)
        emptyState.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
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
            menu.add(0, MENU_ADD_FOLDER, 0, getString(R.string.add_folder))
            menu.add(0, MENU_ADD_FILES, 1, getString(R.string.add_music))
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_ADD_FOLDER -> folderPicker.launch(null)
                    MENU_ADD_FILES -> filePicker.launch(arrayOf("audio/*"))
                }
                true
            }
            show()
        }
    }

    private fun showNotReadyMessage(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        ioExecutor.shutdown()
        if (::catalog.isInitialized) catalog.close()
        super.onDestroy()
    }

    private companion object {
        const val MENU_ADD_FOLDER = 1001
        const val MENU_ADD_FILES = 1002
    }
}
