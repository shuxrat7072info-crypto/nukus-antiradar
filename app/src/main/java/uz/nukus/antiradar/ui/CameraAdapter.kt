package uz.nukus.antiradar.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import uz.nukus.antiradar.R
import uz.nukus.antiradar.model.RadarCamera
import java.util.Locale

class CameraAdapter(
    private val onCameraClick: (RadarCamera) -> Unit,
    private val onDeleteClick: (RadarCamera) -> Unit
) : RecyclerView.Adapter<CameraAdapter.CameraViewHolder>() {

    private var items: List<RadarCamera> = emptyList()
    private var isNightMode: Boolean = true

    fun submitList(list: List<RadarCamera>) {
        items = list
        notifyDataSetChanged()
    }

    fun setNightMode(night: Boolean) {
        if (isNightMode != night) {
            isNightMode = night
            notifyDataSetChanged()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CameraViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_camera, parent, false)
        return CameraViewHolder(view)
    }

    override fun onBindViewHolder(holder: CameraViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class CameraViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvSpeed: TextView = itemView.findViewById(R.id.tvItemSpeed)
        private val tvName: TextView = itemView.findViewById(R.id.tvItemName)
        private val tvCoords: TextView = itemView.findViewById(R.id.tvItemCoords)
        private val btnDelete: TextView = itemView.findViewById(R.id.btnItemDelete)

        fun bind(camera: RadarCamera) {
            val ctx = itemView.context
            if (isNightMode) {
                itemView.setBackgroundResource(R.drawable.bg_card_dark)
                tvName.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                tvCoords.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            } else {
                itemView.setBackgroundColor(Color.WHITE)
                tvName.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary_light))
                tvCoords.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary_light))
            }

            tvSpeed.text = camera.speedLimit.toString()
            tvName.text = "${camera.name} • ${camera.type.labelUz}"
            val srcLabel = if (camera.source == "user") "Shaxsiy" else "OSM"
            tvCoords.text = String.format(
                Locale.US,
                "%.5f, %.5f • %s",
                camera.lat,
                camera.lon,
                srcLabel
            )

            itemView.setOnClickListener { onCameraClick(camera) }
            btnDelete.visibility = View.VISIBLE
            btnDelete.setOnClickListener { onDeleteClick(camera) }
        }
    }
}
