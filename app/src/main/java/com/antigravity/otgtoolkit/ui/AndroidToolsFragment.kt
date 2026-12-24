package com.antigravity.otgtoolkit.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.databinding.FragmentAndroidToolsBinding

class AndroidToolsFragment : Fragment() {

    private var _binding: FragmentAndroidToolsBinding? = null
    private val binding get() = _binding!!

    private val adbFragment = AdbFragment()
    private val fastbootFragment = FastbootFragment()

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAndroidToolsBinding.inflate(inflater, containerView, false)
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

        binding.tabAdb.setOnClickListener { selectTab(0) }
        binding.tabFastboot.setOnClickListener { selectTab(1) }
        updateTabStyle(0)
    }

    private fun selectTab(index: Int) {
        val showAdb = index == 0
        val adb = childFragmentManager.findFragmentByTag("adb_child") ?: adbFragment
        val fb = childFragmentManager.findFragmentByTag("fb_child") ?: fastbootFragment
        childFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.fade_slide_in, R.anim.fade_out)
            .apply {
                if (showAdb) hide(fb).show(adb) else hide(adb).show(fb)
            }
            .commit()
        updateTabStyle(index)
    }

    private fun updateTabStyle(index: Int) {
        val b = _binding ?: return
        val activeColor = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        if (index == 0) {
            b.tabAdb.setBackgroundResource(R.drawable.bg_miuix_segment_active)
            b.tabAdb.setTextColor(activeColor)
            b.tabAdb.typeface = Typeface.DEFAULT_BOLD
            b.tabFastboot.background = null
            b.tabFastboot.setTextColor(inactiveColor)
            b.tabFastboot.typeface = Typeface.DEFAULT
        } else {
            b.tabFastboot.setBackgroundResource(R.drawable.bg_miuix_segment_active)
            b.tabFastboot.setTextColor(activeColor)
            b.tabFastboot.typeface = Typeface.DEFAULT_BOLD
            b.tabAdb.background = null
            b.tabAdb.setTextColor(inactiveColor)
            b.tabAdb.typeface = Typeface.DEFAULT
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
