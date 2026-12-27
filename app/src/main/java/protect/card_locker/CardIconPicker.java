package protect.card_locker;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;

import protect.card_locker.shared.ForegroundColorHelper;

public final class CardIconPicker {
    public interface Listener {
        void onIconSelected(@Nullable String iconId);
    }

    private static final class Item {
        final String id;
        final int drawableRes;
        final String name;

        Item(String id, int drawableRes, String name) {
            this.id = id;
            this.drawableRes = drawableRes;
            this.name = name;
        }
    }

    private CardIconPicker() {
    }

    public static void show(Context context, @Nullable String selectedIcon, int headerColor, Listener listener) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View content = LayoutInflater.from(context).inflate(
                R.layout.card_icon_picker, new android.widget.FrameLayout(context), false);
        RecyclerView grid = content.findViewById(R.id.iconPickerGrid);
        grid.setLayoutManager(new GridLayoutManager(context, 4));

        List<Item> items = new ArrayList<>();
        items.add(new Item(null, 0, context.getString(R.string.icon_letter)));
        for (CardTemplates.Template template : CardTemplates.getTemplates(context)) {
            items.add(new Item(template.id, template.drawableRes, template.name));
        }

        int foreground = ForegroundColorHelper.Companion.needsDarkForeground(headerColor) ? Color.BLACK : Color.WHITE;
        grid.setAdapter(new RecyclerView.Adapter<IconViewHolder>() {
            @NonNull
            @Override
            public IconViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                View view = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.card_icon_picker_item, parent, false);
                return new IconViewHolder(view);
            }

            @Override
            public void onBindViewHolder(@NonNull IconViewHolder holder, int position) {
                Item item = items.get(position);
                holder.card.setCardBackgroundColor(headerColor);
                boolean selected = item.id == null
                        ? selectedIcon == null
                        : item.id.equals(selectedIcon);
                holder.card.setStrokeWidth(selected ? Math.round(2 * context.getResources().getDisplayMetrics().density) : 0);
                holder.card.setStrokeColor(foreground);
                holder.name.setText(item.name);
                if (item.id == null) {
                    holder.image.setVisibility(View.GONE);
                    holder.letter.setVisibility(View.VISIBLE);
                    holder.letter.setTextColor(foreground);
                } else {
                    holder.letter.setVisibility(View.GONE);
                    holder.image.setVisibility(View.VISIBLE);
                    holder.image.setImageDrawable(AppCompatResources.getDrawable(context, item.drawableRes));
                    holder.image.setColorFilter(foreground);
                }
                holder.itemView.setOnClickListener(v -> {
                    listener.onIconSelected(item.id);
                    dialog.dismiss();
                });
            }

            @Override
            public int getItemCount() {
                return items.size();
            }
        });

        dialog.setContentView(content);
        dialog.show();
    }

    private static final class IconViewHolder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView image;
        final TextView letter;
        final TextView name;

        IconViewHolder(@NonNull View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.iconPickerCard);
            image = itemView.findViewById(R.id.iconPickerImage);
            letter = itemView.findViewById(R.id.iconPickerLetter);
            name = itemView.findViewById(R.id.iconPickerName);
        }
    }
}
