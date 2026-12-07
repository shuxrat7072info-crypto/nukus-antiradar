package uz.nukus.antiradar.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import uz.nukus.antiradar.R
import uz.nukus.antiradar.model.RadarCamera
import java.util.Locale

class CameraAdapter(
    private val onCameraClick: (RadarCamera) -> Unit,
    private val onDeleteClick: (RadarCamera) -> Unit
) : RecyclerView.Adapter<CameraAdapter.CameraViewHolder>() {

    private var items: List<RadarCamera> = emptyList()

    fun submitList(list: List<RadarCamera>) {
        items = list
        notifyDataSetChanged()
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
            tvSpeed.text = camera.speedLimit.toString()
            tvName.text = "${camera.name} (${camera.type.labelUz})"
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
