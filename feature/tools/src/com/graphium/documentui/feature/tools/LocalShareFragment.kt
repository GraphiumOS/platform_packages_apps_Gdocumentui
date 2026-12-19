package com.graphium.documentui.feature.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.feature.tools.databinding.FragmentLocalShareBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class LocalShareFragment : Fragment() {

    private var _binding: FragmentLocalShareBinding? = null
    private val binding get() = _binding!!

    private val adapter = ToolRowAdapter()

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        viewLifecycleOwner.lifecycleScope.launch {
            val paths = uris.mapNotNull {
                UriStagingHelper.stageUriToCache(requireContext(), it, "lan_share")?.absolutePath
            }
            if (paths.isNotEmpty()) {
                requireContext().graphiumContainer().localShareServer.addFiles(paths)
                Toast.makeText(requireContext(), "Added ${paths.size} file(s) to LAN share", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLocalShareBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val server = requireContext().graphiumContainer().localShareServer
        val nav = activity as? GraphiumNavigator

        binding.toolbar.setNavigationOnClickListener { nav?.navigateBack() }
        binding.sharedFilesRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.sharedFilesRecycler.adapter = adapter

        binding.toggleServerBtn.setOnClickListener {
            if (server.state.value.isRunning) {
                server.stop()
            } else {
                server.start()
            }
        }

        binding.copyUrlBtn.setOnClickListener {
            val url = server.state.value.url
            if (url.isNotBlank()) {
                val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("GraphiumOS Local Share URL", url))
                Toast.makeText(requireContext(), "Copied $url", Toast.LENGTH_SHORT).show()
            }
        }

        binding.addFilesBtn.setOnClickListener {
            pickFiles.launch(arrayOf("*/*"))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                server.state.collectLatest { state ->
                    val b = _binding ?: return@collectLatest
                    b.serverStatusText.text = if (state.isRunning) {
                        "Server Running • ${state.servedRequests} request(s) served"
                    } else {
                        state.errorMessage ?: "Server Stopped"
                    }
                    b.serverUrlText.text = if (state.isRunning) {
                        "Open on any device on the same Wi-Fi:\n${state.url}"
                    } else {
                        "Start the server to share files over local Wi-Fi (no internet required)"
                    }
                    b.toggleServerBtn.text = if (state.isRunning) "Stop Server" else "Start Server"
                    b.copyUrlBtn.isEnabled = state.isRunning && state.url.isNotBlank()
                    b.sharedFilesCountText.text = "Shared Files (${state.sharedFiles.size})"

                    adapter.submitList(state.sharedFiles.map { file ->
                        ToolRowUi(
                            id = file.absolutePath,
                            title = file.name,
                            subtitle = FormatUtils.formatFileSize(file.length()),
                            actionLabel = "Remove",
                            onActionClick = { server.removeFile(file.absolutePath) }
                        )
                    })
                }
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
