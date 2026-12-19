package com.graphium.documentui.feature.tools

import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.graphium.documentui.core.data.di.graphiumContainer
import com.graphium.documentui.core.data.tools.TargetImageFormat
import com.graphium.documentui.core.designsystem.GraphiumNavigator
import com.graphium.documentui.feature.tools.databinding.FragmentBatchConverterBinding
import kotlinx.coroutines.launch
import java.io.File

class BatchConverterFragment : Fragment() {

    private var _binding: FragmentBatchConverterBinding? = null
    private val binding get() = _binding!!

    private var pendingMode: ConvertAction = ConvertAction.IMAGES_FORMAT

    private enum class ConvertAction { IMAGES_FORMAT, IMAGES_TO_PDF, TEXT_TO_PDF, CSV_TO_JSON }

    private val pickMultiple = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val container = requireContext().graphiumContainer()
        val outDir = outputDir()
        viewLifecycleOwner.lifecycleScope.launch {
            val staged = uris.mapNotNull { UriStagingHelper.stageUriToCache(requireContext(), it, "convert_in") }
            if (staged.isEmpty()) {
                appendLog("Could not read selected files.")
                return@launch
            }
            when (pendingMode) {
                ConvertAction.IMAGES_FORMAT -> {
                    val format = when (binding.formatChipGroup.checkedChipId) {
                        R.id.chipJpeg -> TargetImageFormat.JPEG
                        R.id.chipPng -> TargetImageFormat.PNG
                        else -> TargetImageFormat.WEBP
                    }
                    appendLog("Converting ${staged.size} image(s) to ${format.label}...")
                    container.batchConverter.convertImages(staged.map { it.absolutePath }, outDir, format)
                        .onSuccess { files ->
                            appendLog("Converted ${files.size} file(s) → ${outDir.absolutePath}")
                            Toast.makeText(requireContext(), "Converted ${files.size} image(s)", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                ConvertAction.IMAGES_TO_PDF -> {
                    val pdfOut = File(outDir, "images_${System.currentTimeMillis()}.pdf")
                    appendLog("Exporting ${staged.size} image(s) to ${pdfOut.name}...")
                    container.batchConverter.imagesToPdf(staged.map { it.absolutePath }, pdfOut)
                        .onSuccess { file ->
                            appendLog("Created PDF → ${file.absolutePath}")
                            Toast.makeText(requireContext(), "Saved ${file.name}", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                else -> Unit
            }
        }
    }

    private val pickSingle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val container = requireContext().graphiumContainer()
        val outDir = outputDir()
        viewLifecycleOwner.lifecycleScope.launch {
            val staged = UriStagingHelper.stageUriToCache(requireContext(), uri, "convert_in")
            if (staged == null) {
                appendLog("Unable to read selected file.")
                return@launch
            }
            when (pendingMode) {
                ConvertAction.TEXT_TO_PDF -> {
                    val pdfOut = File(outDir, "${staged.nameWithoutExtension}.pdf")
                    appendLog("Rendering ${staged.name} to PDF...")
                    container.batchConverter.textFileToPdf(staged, pdfOut)
                        .onSuccess { file ->
                            appendLog("Created PDF → ${file.absolutePath}")
                            Toast.makeText(requireContext(), "Saved ${file.name}", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                ConvertAction.CSV_TO_JSON -> {
                    val jsonOut = File(outDir, "${staged.nameWithoutExtension}.json")
                    appendLog("Converting ${staged.name} to JSON...")
                    container.batchConverter.csvToJson(staged, jsonOut)
                        .onSuccess { file ->
                            appendLog("Created JSON → ${file.absolutePath}")
                            Toast.makeText(requireContext(), "Saved ${file.name}", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { appendLog("Error: ${it.message}") }
                }
                else -> Unit
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBatchConverterBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val nav = activity as? GraphiumNavigator
        binding.toolbar.setNavigationOnClickListener { nav?.navigateBack() }

        binding.convertImagesBtn.setOnClickListener {
            pendingMode = ConvertAction.IMAGES_FORMAT
            pickMultiple.launch(arrayOf("image/*"))
        }
        binding.imagesToPdfBtn.setOnClickListener {
            pendingMode = ConvertAction.IMAGES_TO_PDF
            pickMultiple.launch(arrayOf("image/*"))
        }
        binding.textToPdfBtn.setOnClickListener {
            pendingMode = ConvertAction.TEXT_TO_PDF
            pickSingle.launch(arrayOf("text/*", "*/*"))
        }
        binding.csvToJsonBtn.setOnClickListener {
            pendingMode = ConvertAction.CSV_TO_JSON
            pickSingle.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*"))
        }
    }

    private fun outputDir(): File {
        val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val preferred = File(docs, "GraphiumConverted")
        return if (preferred.exists() || preferred.mkdirs()) preferred else File(requireContext().filesDir, "GraphiumConverted").apply { mkdirs() }
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        val prev = b.converterLogText.text?.toString().orEmpty()
        b.converterLogText.text = "$prev\n• $line"
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
