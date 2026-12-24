package com.antigravity.otgtoolkit.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.databinding.FragmentIosSuiteBinding

class IosSuiteFragment : Fragment() {

    private var _binding: FragmentIosSuiteBinding? = null
    private val binding get() = _binding!!

    private val toolboxFragment = IosToolboxFragment()
    private val jailbreakFragment = IosJailbreakFragment()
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
                .add(R.id.iosSuiteContainer, jailbreakFragment, "ios_jailbreak").hide(jailbreakFragment)
                .add(R.id.iosSuiteContainer, toolboxFragment, "ios_toolbox")
                .commit()
        }

        binding.tabIosToolbox.setOnClickListener { selectTab(0) }
        binding.tabIosJailbreak.setOnClickListener { selectTab(1) }
        binding.tabIosLegacy.setOnClickListener { selectTab(2) }
        updateTabStyle(0)
    }

    fun selectTab(index: Int) {
        if (!isAdded) return
        val toolbox = childFragmentManager.findFragmentByTag("ios_toolbox") ?: toolboxFragment
        val jb = childFragmentManager.findFragmentByTag("ios_jailbreak") ?: jailbreakFragment
        val legacy = childFragmentManager.findFragmentByTag("ios_legacy") ?: legacyKitFragment
        val targets = listOf(toolbox, jb, legacy)
        childFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.fade_slide_in, R.anim.fade_out)
            .apply {
                targets.forEachIndexed { i, frag ->
                    if (i == index) show(frag) else hide(frag)
                }
            }
            .commit()
        updateTabStyle(index)
    }

    private fun updateTabStyle(index: Int) {
        val b = _binding ?: return
        val activeColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val tabs: List<TextView> = listOf(b.tabIosToolbox, b.tabIosJailbreak, b.tabIosLegacy)
        tabs.forEachIndexed { i, tv ->
            if (i == index) {
                tv.setBackgroundResource(R.drawable.bg_miuix_segment_active)
                tv.setTextColor(activeColor)
                tv.typeface = Typeface.DEFAULT_BOLD
            } else {
                tv.background = null
                tv.setTextColor(inactiveColor)
                tv.typeface = Typeface.DEFAULT
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
