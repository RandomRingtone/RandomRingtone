package com.lilly.randombell

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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

    private var previewPlayer: MediaPlayer? = null
    private var previewPrepared = false
    private var previewQueue: List<Long> = emptyList()
    private var previewIndex = -1
    private var isSeeking = false

    private val progressUpdate = object : Runnable {
        override fun run() {
            val player = previewPlayer ?: return
            if (previewPrepared && !isSeeking) {
                try {
                    findViewById<SeekBar>(R.id.playbackSeekBar).progress = player.currentPosition
                } catch (_: IllegalStateException) {
                    releasePreview()
                    return
                }
            }
            mainHandler.postDelayed(this, PROGRESS_INTERVAL_MS)
        }
    }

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

    private val phonePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Toast.makeText(
            this,
            if (granted) R.string.phone_permission_granted else R.string.phone_permission_denied,
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        catalog = AudioCatalog(this)
        emptyState = findViewById(R.id.emptyState)
        searchInput = findViewById(R.id.searchInput)

        val recyclerView = findViewById<RecyclerView>(R.id.musicList)
        musicAdapter = MusicListAdapter(
            onSelectionChanged = { trackId, selected ->
                catalog.setTrackSelected(trackId, selected)
                if (selected) {
                    ioExecutor.execute {
                        RandomToneManager.prepareTrack(this, catalog, trackId)
                        mainHandler.post { refreshList() }
                    }
                }
            },
            onTrackClicked = ::playPreview
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = musicAdapter

        val tabs = findViewById<TabLayout>(R.id.mainTabs)
        tabs.addTab(tabs.newTab().setText(R.string.tab_ringtone))
        tabs.addTab(tabs.newTab().setText(R.string.tab_notification))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                stopPreview()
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

        findViewById<View>(R.id.previousButton).setOnClickListener { playPrevious() }
        findViewById<View>(R.id.playButton).setOnClickListener { togglePreview() }
        findViewById<View>(R.id.nextButton).setOnClickListener { playNext() }
        configureSeekBar()

        refreshList()
        ioExecutor.execute {
            RandomToneManager.prepareSelected(this, catalog, AudioTab.RINGTONE)
            RandomToneManager.prepareSelected(this, catalog, AudioTab.NOTIFICATION)
            mainHandler.post { refreshList() }
        }
    }

    private fun configureSeekBar() {
        findViewById<SeekBar>(R.id.playbackSeekBar).setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) = Unit

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    isSeeking = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    val player = previewPlayer
                    if (player != null && previewPrepared) {
                        try {
                            player.seekTo(seekBar.progress)
                        } catch (_: IllegalStateException) {
                            // The player may have been released while dragging.
                        }
                    }
                    isSeeking = false
                }
            }
        )
    }

    private fun playPreview(trackId: Long) {
        val track = catalog.getTrackById(trackId) ?: return
        previewQueue = catalog.getTracks(activeTab).map { it.id }
        previewIndex = previewQueue.indexOf(trackId)
        releasePreview()

        findViewById<android.widget.TextView>(R.id.currentTrackName).text = track.displayName
        val seekBar = findViewById<SeekBar>(R.id.playbackSeekBar)
        seekBar.progress = 0
        seekBar.max = 1
        findViewById<com.google.android.material.button.MaterialButton>(R.id.playButton)
            .setText(R.string.loading)

        try {
            previewPlayer = MediaPlayer().apply {
                setOnPreparedListener { player ->
                    previewPrepared = true
                    seekBar.max = player.duration.coerceAtLeast(1)
                    player.start()
                    findViewById<com.google.android.material.button.MaterialButton>(R.id.playButton)
                        .setText(R.string.pause)
                    mainHandler.removeCallbacks(progressUpdate)
                    mainHandler.post(progressUpdate)
                }
                setOnCompletionListener {
                    playNext()
                }
                setOnErrorListener { _, _, _ ->
                    Toast.makeText(this@MainActivity, R.string.preview_failed, Toast.LENGTH_SHORT).show()
                    stopPreview()
                    true
                }
                setDataSource(this@MainActivity, Uri.parse(track.sourceUri))
                prepareAsync()
            }
        } catch (_: Exception) {
            stopPreview()
            Toast.makeText(this, R.string.preview_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePreview() {
        val player = previewPlayer
        if (player == null) {
            val firstId = catalog.getTracks(activeTab).firstOrNull()?.id
            if (firstId != null) playPreview(firstId)
            return
        }
        if (!previewPrepared) return
        try {
            if (player.isPlaying) {
                player.pause()
                findViewById<com.google.android.material.button.MaterialButton>(R.id.playButton)
                    .setText(R.string.play)
            } else {
                player.start()
                findViewById<com.google.android.material.button.MaterialButton>(R.id.playButton)
                    .setText(R.string.pause)
            }
        } catch (_: IllegalStateException) {
            stopPreview()
        }
    }

    private fun playPrevious() {
        if (previewQueue.isEmpty()) {
            togglePreview()
            return
        }
        val nextIndex = (previewIndex - 1).coerceAtLeast(0)
        playPreview(previewQueue[nextIndex])
    }

    private fun playNext() {
        if (previewQueue.isEmpty()) {
            stopPreview()
            return
        }
        val nextIndex = previewIndex + 1
        if (nextIndex >= previewQueue.size) {
            stopPreview()
        } else {
            playPreview(previewQueue[nextIndex])
        }
    }

    private fun stopPreview() {
        releasePreview()
        findViewById<SeekBar>(R.id.playbackSeekBar).apply {
            progress = 0
            max = 1
        }
        findViewById<com.google.android.material.button.MaterialButton>(R.id.playButton)
            .setText(R.string.play)
    }

    private fun releasePreview() {
        mainHandler.removeCallbacks(progressUpdate)
        previewPrepared = false
        previewPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: IllegalStateException) {
                // Player already stopped or not prepared.
            }
            try {
                player.release()
            } catch (_: Exception) {
                // Ignore already released players.
            }
        }
        previewPlayer = null
    }

    override fun onStop() {
        stopPreview()
        super.onStop()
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
        val targetTab = activeTab
        ioExecutor.execute {
            catalog.scanFolder(this, sourceId, uri)
            RandomToneManager.prepareSelected(this, catalog, targetTab)
            mainHandler.post {
                refreshList()
                Toast.makeText(this, R.string.folder_scan_complete, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun addFiles(uris: List<Uri>) {
        val targetTab = activeTab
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
            RandomToneManager.prepareSelected(this, catalog, targetTab)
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
            menu.add(0, MENU_PERMISSIONS, 0, getString(R.string.menu_permissions))
            menu.add(0, MENU_HISTORY, 1, getString(R.string.menu_history))
            menu.add(0, MENU_SETTINGS, 2, getString(R.string.menu_settings))
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_PERMISSIONS -> showPermissionDialog()
                    MENU_HISTORY, MENU_SETTINGS -> showNotReadyMessage(R.string.feature_pending)
                }
                true
            }
            show()
        }
    }

    private fun showPermissionDialog() {
        val phoneGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        val canWriteSettings = Settings.System.canWrite(this)
        val notificationAccess = isNotificationAccessEnabled()
        val items = arrayOf(
            getString(if (phoneGranted) R.string.permission_phone_granted else R.string.permission_phone_required),
            getString(if (canWriteSettings) R.string.permission_settings_granted else R.string.permission_settings_required),
            getString(if (notificationAccess) R.string.permission_notification_granted else R.string.permission_notification_required)
        )

        AlertDialog.Builder(this)
            .setTitle(R.string.permission_title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> if (!phoneGranted) {
                        phonePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                    }
                    1 -> if (!canWriteSettings) {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:$packageName")
                            )
                        )
                    }
                    2 -> if (!notificationAccess) {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun isNotificationAccessEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val component = ComponentName(this, NotificationSoundListener::class.java)
        return enabled.split(':').any { it.equals(component.flattenToString(), ignoreCase = true) }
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
        const val MENU_PERMISSIONS = 1003
        const val MENU_HISTORY = 1004
        const val MENU_SETTINGS = 1005
        const val PROGRESS_INTERVAL_MS = 300L
    }
}
