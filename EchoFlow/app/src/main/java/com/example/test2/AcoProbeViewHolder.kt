package com.example.test2

import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.RecyclerView
import com.example.test2.databinding.ItemAcoProbeBinding

class AcoProbeViewHolder(
    val viewBinding: ItemAcoProbeBinding,
    val lifecycleOwner: LifecycleOwner?
) : RecyclerView.ViewHolder(viewBinding.root)