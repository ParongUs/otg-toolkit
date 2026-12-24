package com.antigravity.otgtoolkit.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.databinding.FragmentSamsungSuiteBinding

class SamsungSuiteFragment : Fragment() {

    private var _binding: FragmentSamsungSuiteBinding? = null
    private val binding get() = _binding!!

    private val toolsFragment = SamsungToolsFragment()
    private val odinFragment = OdinFragment()

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSamsungSuiteBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (childFragmentManager.findFragmentByTag("samsung_tools") == null) {
            childFragmentManager.beginTransaction()
                .add(R.id.samsungSuiteContainer, odinFragment, "samsung_odin").hide(odinFragment)
                .add(R.id.samsungSuiteContainer, toolsFragment, "samsung_tools")
                .commit()
        }

        binding.tabSamTools.setOnClickListener { selectTab(0) }
        binding.tabSamOdin.setOnClickListener { selectTab(1) }
        updateTabStyle(0)
    }

    fun selectTab(index: Int) {
        if (!isAdded) return
        val showTools = index == 0
        val tools = childFragmentManager.findFragmentByTag("samsung_tools") ?: toolsFragment
        val odin = childFragmentManager.findFragmentByTag("samsung_odin") ?: odinFragment
        childFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.fade_slide_in, R.anim.fade_out)
            .apply {
                if (showTools) hide(odin).show(tools) else hide(tools).show(odin)
            }
            .commit()
        updateTabStyle(index)
    }

    private fun updateTabStyle(index: Int) {
        val b = _binding ?: return
        val activeColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        if (index == 0) {
            b.tabSamTools.setBackgroundResource(R.drawable.bg_miuix_segment_active)
            b.tabSamTools.setTextColor(activeColor)
            b.tabSamTools.typeface = Typeface.DEFAULT_BOLD
            b.tabSamOdin.background = null
            b.tabSamOdin.setTextColor(inactiveColor)
            b.tabSamOdin.typeface = Typeface.DEFAULT
        } else {
            b.tabSamOdin.setBackgroundResource(R.drawable.bg_miuix_segment_active)
            b.tabSamOdin.setTextColor(activeColor)
            b.tabSamOdin.typeface = Typeface.DEFAULT_BOLD
            b.tabSamTools.background = null
            b.tabSamTools.setTextColor(inactiveColor)
            b.tabSamTools.typeface = Typeface.DEFAULT
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
