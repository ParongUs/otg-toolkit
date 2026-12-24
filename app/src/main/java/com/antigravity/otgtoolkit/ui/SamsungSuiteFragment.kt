package com.antigravity.otgtoolkit.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.databinding.FragmentSamsungSuiteBinding
import com.google.android.material.tabs.TabLayout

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

        binding.samsungTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val showTools = tab.position == 0
                val tools = childFragmentManager.findFragmentByTag("samsung_tools") ?: toolsFragment
                val odin = childFragmentManager.findFragmentByTag("samsung_odin") ?: odinFragment
                childFragmentManager.beginTransaction()
                    .apply {
                        if (showTools) hide(odin).show(tools) else hide(tools).show(odin)
                    }
                    .commit()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    fun selectTab(index: Int) {
        _binding?.samsungTabs?.getTabAt(index)?.select()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
