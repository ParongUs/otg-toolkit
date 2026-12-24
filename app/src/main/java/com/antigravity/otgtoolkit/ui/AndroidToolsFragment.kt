package com.antigravity.otgtoolkit.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.databinding.FragmentAndroidToolsBinding
import com.google.android.material.tabs.TabLayout

class AndroidToolsFragment : Fragment() {

    private var _binding: FragmentAndroidToolsBinding? = null
    private val binding get() = _binding!!

    private val adbFragment = AdbFragment()
    private val fastbootFragment = FastbootFragment()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAndroidToolsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (childFragmentManager.findFragmentByTag("adb_child") == null) {
            childFragmentManager.beginTransaction()
                .add(R.id.androidToolsContainer, fastbootFragment, "fb_child").hide(fastbootFragment)
                .add(R.id.androidToolsContainer, adbFragment, "adb_child")
                .commit()
        }

        binding.androidToolTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val showAdb = tab.position == 0
                val adb = childFragmentManager.findFragmentByTag("adb_child") ?: adbFragment
                val fb = childFragmentManager.findFragmentByTag("fb_child") ?: fastbootFragment
                childFragmentManager.beginTransaction()
                    .apply {
                        if (showAdb) {
                            hide(fb).show(adb)
                        } else {
                            hide(adb).show(fb)
                        }
                    }
                    .commit()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
