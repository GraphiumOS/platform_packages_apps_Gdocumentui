package com.graphium.documentui.feature.tools

import android.content.Intent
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
import com.google.android.material.materialswitch.MaterialSwitch
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.data.storage.StoragePermissionHelper
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.DashboardSection
import com.graphium.documentui.core.model.ThemeMode
import com.graphium.documentui.feature.tools.databinding.FragmentSettingsBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private var updatingUi = false

    private val safTreePicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            requireContext().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        viewLifecycleOwner.lifecycleScope.launch {
            requireContext().graphiumContainer().preferencesRepository.addSafTreeUri(uri.toString())
            Toast.makeText(requireContext(), "Mounted SAF folder!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val container = requireContext().graphiumContainer()
        val prefsRepo = container.preferencesRepository
        val nav = activity as? GraphiumNavigator

        binding.toolbar.setNavigationOnClickListener { nav?.navigateBack() }

        val sectionSwitches = mutableMapOf<DashboardSection, MaterialSwitch>()
        DashboardSection.entries.forEach { section ->
            val sw = MaterialSwitch(requireContext()).apply {
                text = section.title
                setOnCheckedChangeListener { _, _ ->
                    if (!updatingUi) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            prefsRepo.toggleDashboardSection(section)
                        }
                    }
                }
            }
            sectionSwitches[section] = sw
            binding.dashboardSectionsContainer.addView(sw)
        }

        binding.themeChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (updatingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val mode = when (checkedIds.first()) {
                R.id.themeLightChip -> ThemeMode.LIGHT
                R.id.themeDarkChip -> ThemeMode.DARK
                R.id.themeAmoledChip -> ThemeMode.AMOLED
                else -> ThemeMode.SYSTEM
            }
            viewLifecycleOwner.lifecycleScope.launch {
                prefsRepo.setThemeMode(mode)
            }
        }

        binding.dynamicColorSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingUi) {
                viewLifecycleOwner.lifecycleScope.launch { prefsRepo.setDynamicColor(isChecked) }
            }
        }

        binding.showHiddenSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingUi) {
                viewLifecycleOwner.lifecycleScope.launch { prefsRepo.setShowHiddenFiles(isChecked) }
            }
        }

        binding.contentIndexingSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingUi) {
                viewLifecycleOwner.lifecycleScope.launch { prefsRepo.setContentIndexingEnabled(isChecked) }
            }
        }

        binding.vaultBiometricSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingUi) {
                viewLifecycleOwner.lifecycleScope.launch { prefsRepo.setVaultBiometric(isChecked) }
            }
        }

        binding.reindexNowBtn.setOnClickListener {
            container.triggerBackgroundIndex()
            Toast.makeText(requireContext(), "Background storage indexing started", Toast.LENGTH_SHORT).show()
        }

        binding.grantAllFilesBtn.setOnClickListener {
            nav?.requestAllFilesPermission()
        }

        binding.mountSafBtn.setOnClickListener {
            safTreePicker.launch(null)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                prefsRepo.preferencesFlow.collectLatest { prefs ->
                    val b = _binding ?: return@collectLatest
                    updatingUi = true
                    val chipId = when (prefs.themeMode) {
                        ThemeMode.SYSTEM -> R.id.themeSystemChip
                        ThemeMode.LIGHT -> R.id.themeLightChip
                        ThemeMode.DARK -> R.id.themeDarkChip
                        ThemeMode.AMOLED -> R.id.themeAmoledChip
                    }
                    if (b.themeChipGroup.checkedChipId != chipId) {
                        b.themeChipGroup.check(chipId)
                    }
                    b.dynamicColorSwitch.isChecked = prefs.dynamicColor
                    b.showHiddenSwitch.isChecked = prefs.showHiddenFiles
                    b.contentIndexingSwitch.isChecked = prefs.contentIndexingEnabled
                    b.vaultBiometricSwitch.isChecked = prefs.vaultBiometricEnabled
                    sectionSwitches.forEach { (section, sw) ->
                        sw.isChecked = section in prefs.enabledDashboardSections
                    }
                    updatingUi = false
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val ctx = context ?: return
        val b = _binding ?: return
        val perm = StoragePermissionHelper.checkPermissions(ctx)
        b.permissionStatusText.text = buildString {
            append("All-Files Access: ${if (perm.hasAllFilesAccess) "Granted" else "Not granted"}")
            append("  •  Media Access: ${if (perm.hasMediaAccess) "Granted" else "Not granted"}")
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
