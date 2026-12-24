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
import com.antigravity.otgtoolkit.databinding.FragmentAndroidToolsBinding

class AndroidToolsFragment : Fragment() {

    private var _binding: FragmentAndroidToolsBinding? = null
    private val binding get() = _binding!!

    private val adbFragment = AdbFragment()
    private val fastbootFragment = FastbootFragment()
    private val rootFragment = AndroidRootFragment()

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
                .add(R.id.androidToolsContainer, rootFragment, "root_child").hide(rootFragment)
                .add(R.id.androidToolsContainer, fastbootFragment, "fb_child").hide(fastbootFragment)
                .add(R.id.androidToolsContainer, adbFragment, "adb_child")
                .commit()
        }

        binding.tabAdb.setOnClickListener { selectTab(0) }
        binding.tabFastboot.setOnClickListener { selectTab(1) }
        binding.tabRoot.setOnClickListener { selectTab(2) }
        updateTabStyle(0)
    }

    private fun selectTab(index: Int) {
        val adb = childFragmentManager.findFragmentByTag("adb_child") ?: adbFragment
        val fb = childFragmentManager.findFragmentByTag("fb_child") ?: fastbootFragment
        val root = childFragmentManager.findFragmentByTag("root_child") ?: rootFragment
        val targets = listOf(adb, fb, root)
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
        val tabs: List<TextView> = listOf(b.tabAdb, b.tabFastboot, b.tabRoot)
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
