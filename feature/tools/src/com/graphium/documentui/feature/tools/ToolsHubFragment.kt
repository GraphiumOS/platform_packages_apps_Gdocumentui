package com.graphium.documentui.feature.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.feature.tools.databinding.FragmentToolsHubBinding

class ToolsHubFragment : Fragment() {

    private var _binding: FragmentToolsHubBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentToolsHubBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val nav = activity as? GraphiumNavigator
        binding.cardCleaner.setOnClickListener { nav?.openCleaner() }
        binding.cardVault.setOnClickListener { nav?.openVault() }
        binding.cardConverter.setOnClickListener { nav?.openBatchConverter() }
        binding.cardLocalShare.setOnClickListener { nav?.openLocalShare() }
        binding.cardTrash.setOnClickListener { nav?.openTrash() }
        binding.cardSettings.setOnClickListener { nav?.openSettings() }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
