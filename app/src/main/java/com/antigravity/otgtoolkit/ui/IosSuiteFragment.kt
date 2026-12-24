package com.antigravity.otgtoolkit.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.databinding.FragmentIosSuiteBinding
import com.google.android.material.tabs.TabLayout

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

        binding.iosTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val showToolbox = tab.position == 0
                val toolbox = childFragmentManager.findFragmentByTag("ios_toolbox") ?: toolboxFragment
                val legacy = childFragmentManager.findFragmentByTag("ios_legacy") ?: legacyKitFragment
                childFragmentManager.beginTransaction()
                    .apply {
                        if (showToolbox) hide(legacy).show(toolbox) else hide(toolbox).show(legacy)
                    }
                    .commit()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    fun selectTab(index: Int) {
        _binding?.iosTabs?.getTabAt(index)?.select()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
