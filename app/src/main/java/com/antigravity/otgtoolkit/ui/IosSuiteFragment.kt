package com.antigravity.otgtoolkit.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.databinding.FragmentIosSuiteBinding

class IosSuiteFragment : Fragment() {

    private var _binding: FragmentIosSuiteBinding? = null
    private val binding get() = _binding!!

    private val toolboxFragment = IosToolboxFragment()
    private val legacyKitFragment = IosKitFragment()

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentIosSuiteBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (childFragmentManager.findFragmentByTag("ios_toolbox") == null) {
            childFragmentManager.beginTransaction()
                .add(R.id.iosSuiteContainer, legacyKitFragment, "ios_legacy").hide(legacyKitFragment)
                .add(R.id.iosSuiteContainer, toolboxFragment, "ios_toolbox")
                .commit()
        }

        binding.tabIosToolbox.setOnClickListener { selectTab(0) }
        binding.tabIosLegacy.setOnClickListener { selectTab(1) }
        updateTabStyle(0)
    }

    fun selectTab(index: Int) {
        if (!isAdded) return
        val showToolbox = index == 0
        val toolbox = childFragmentManager.findFragmentByTag("ios_toolbox") ?: toolboxFragment
        val legacy = childFragmentManager.findFragmentByTag("ios_legacy") ?: legacyKitFragment
        childFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.fade_slide_in, R.anim.fade_out)
            .apply {
                if (showToolbox) hide(legacy).show(toolbox) else hide(toolbox).show(legacy)
            }
            .commit()
        updateTabStyle(index)
    }

    private fun updateTabStyle(index: Int) {
        val b = _binding ?: return
        val activeColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        if (index == 0) {
            b.tabIosToolbox.setBackgroundResource(R.drawable.bg_miuix_segment_active)
            b.tabIosToolbox.setTextColor(activeColor)
            b.tabIosToolbox.typeface = Typeface.DEFAULT_BOLD
            b.tabIosLegacy.background = null
            b.tabIosLegacy.setTextColor(inactiveColor)
            b.tabIosLegacy.typeface = Typeface.DEFAULT
        } else {
            b.tabIosLegacy.setBackgroundResource(R.drawable.bg_miuix_segment_active)
            b.tabIosLegacy.setTextColor(activeColor)
            b.tabIosLegacy.typeface = Typeface.DEFAULT_BOLD
            b.tabIosToolbox.background = null
            b.tabIosToolbox.setTextColor(inactiveColor)
            b.tabIosToolbox.typeface = Typeface.DEFAULT
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
