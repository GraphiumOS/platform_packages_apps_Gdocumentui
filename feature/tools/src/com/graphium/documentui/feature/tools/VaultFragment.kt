package com.graphium.documentui.feature.tools

import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.core.model.FormatUtils
import com.graphium.documentui.core.model.VaultItem
import com.graphium.documentui.feature.tools.databinding.FragmentVaultBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class VaultFragment : Fragment() {

    private var _binding: FragmentVaultBinding? = null
    private val binding get() = _binding!!

    private val adapter = ToolRowAdapter()
    private var isUnlocked = false
    private var hasPin = false

    private val pickFileToEncrypt = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        viewLifecycleOwner.lifecycleScope.launch {
            val staged = UriStagingHelper.stageUriToCache(requireContext(), uri, "vault_import")
            if (staged == null) {
                Toast.makeText(requireContext(), "Unable to read selected file", Toast.LENGTH_SHORT).show()
                return@launch
            }
            requireContext().graphiumContainer().vaultManager
                .importFileToVault(staged.absolutePath, deleteOriginal = true)
                .onSuccess {
                    Toast.makeText(requireContext(), "Encrypted ${it.displayName} into Vault", Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    Toast.makeText(requireContext(), it.message ?: "Encryption failed", Toast.LENGTH_LONG).show()
                }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVaultBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val container = requireContext().graphiumContainer()
        val nav = activity as? GraphiumNavigator

        binding.toolbar.setNavigationOnClickListener { nav?.navigateBack() }
        binding.vaultRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.vaultRecycler.adapter = adapter

        binding.lockNowBtn.setOnClickListener {
            container.vaultManager.clearPreviewCache()
            isUnlocked = false
            updateLockUi()
        }

        binding.importVaultFab.setOnClickListener {
            pickFileToEncrypt.launch(arrayOf("*/*"))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            hasPin = container.vaultManager.hasPinConfigured()
            val prefs = container.preferencesRepository.preferencesFlow.first()
            val ctx = context ?: return@launch
            val b = _binding ?: return@launch
            val canBio = BiometricManager.from(ctx).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
            b.biometricBtn.isVisible = hasPin && prefs.vaultBiometricEnabled && canBio
            updateLockUi()
        }

        binding.unlockPinBtn.setOnClickListener {
            val pin = binding.pinEditText.text?.toString().orEmpty().trim()
            if (pin.length < 4) {
                Toast.makeText(requireContext(), "Enter at least 4 digits", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            viewLifecycleOwner.lifecycleScope.launch {
                if (!hasPin) {
                    container.vaultManager.setupPin(pin)
                        .onSuccess {
                            hasPin = true
                            isUnlocked = true
                            _binding?.pinEditText?.setText("")
                            updateLockUi()
                            context?.let { c -> Toast.makeText(c, "Vault PIN configured", Toast.LENGTH_SHORT).show() }
                        }
                        .onFailure {
                            context?.let { c -> Toast.makeText(c, it.message, Toast.LENGTH_SHORT).show() }
                        }
                } else {
                    if (container.vaultManager.verifyPin(pin)) {
                        isUnlocked = true
                        _binding?.pinEditText?.setText("")
                        updateLockUi()
                    } else {
                        context?.let { c -> Toast.makeText(c, "Incorrect Vault PIN", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
        }

        binding.biometricBtn.setOnClickListener { launchBiometricPrompt() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                container.vaultManager.vaultItems.collectLatest { items ->
                    val b = _binding ?: return@collectLatest
                    b.vaultCountText.text = "${items.size} encrypted file(s)"
                    b.vaultEmptyText.isVisible = isUnlocked && items.isEmpty()
                    b.vaultRecycler.isVisible = isUnlocked && items.isNotEmpty()
                    adapter.submitList(items.map { item ->
                        ToolRowUi(
                            id = item.id.toString(),
                            title = item.displayName,
                            subtitle = "${FormatUtils.formatFileSize(item.sizeBytes)} • AES-256-GCM",
                            actionLabel = "Options",
                            onRowClick = { openVaultItem(item) },
                            onActionClick = { showVaultItemDialog(item) }
                        )
                    })
                }
            }
        }
    }

    private fun updateLockUi() {
        val b = _binding ?: return
        b.lockPanel.isVisible = !isUnlocked
        b.unlockedPanel.isVisible = isUnlocked
        b.importVaultFab.isVisible = isUnlocked
        if (!hasPin) {
            b.lockTitleText.text = "Create Vault PIN"
            b.unlockPinBtn.text = "Set PIN & Open Vault"
        } else {
            b.lockTitleText.text = "Unlock Encrypted Vault"
            b.unlockPinBtn.text = "Unlock Vault"
        }
    }

    private fun launchBiometricPrompt() {
        val ctx = context ?: return
        val executor = ContextCompat.getMainExecutor(ctx)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isUnlocked = true
                    updateLockUi()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock GraphiumOS Vault")
            .setSubtitle("Authenticate to access AES-256 encrypted files")
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }

    private fun openVaultItem(item: VaultItem) {
        val ctx = context ?: return
        val nav = activity as? GraphiumNavigator
        viewLifecycleOwner.lifecycleScope.launch {
            ctx.graphiumContainer().vaultManager.decryptToTempFile(item)
                .onSuccess { decrypted -> if (isAdded) nav?.openFilePath(decrypted.absolutePath) }
                .onFailure { context?.let { c -> Toast.makeText(c, it.message, Toast.LENGTH_SHORT).show() } }
        }
    }

    private fun showVaultItemDialog(item: VaultItem) {
        val ctx = context ?: return
        val options = arrayOf("Open Decrypted Preview", "Export to Downloads/VaultExport", "Delete Permanently")
        MaterialAlertDialogBuilder(ctx)
            .setTitle(item.displayName)
            .setItems(options) { _, which ->
                if (!isAdded || _binding == null) return@setItems
                when (which) {
                    0 -> openVaultItem(item)
                    1 -> viewLifecycleOwner.lifecycleScope.launch {
                        val destDir = File(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                            "VaultExport"
                        )
                        ctx.graphiumContainer().vaultManager.exportFromVault(item, destDir, removeFromVault = false)
                            .onSuccess { context?.let { c -> Toast.makeText(c, "Exported to ${it.absolutePath}", Toast.LENGTH_LONG).show() } }
                            .onFailure { context?.let { c -> Toast.makeText(c, it.message, Toast.LENGTH_LONG).show() } }
                    }
                    2 -> viewLifecycleOwner.lifecycleScope.launch {
                        ctx.graphiumContainer().vaultManager.deleteFromVault(item)
                            .onSuccess { context?.let { c -> Toast.makeText(c, "Deleted from Vault", Toast.LENGTH_SHORT).show() } }
                    }
                }
            }
            .show()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
