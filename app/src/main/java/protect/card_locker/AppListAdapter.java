package protect.card_locker;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AppListAdapter extends BaseAdapter {
    public interface Listener {
        void onAppClicked(LaunchableApps.Entry entry);

        void onAppCheckedChanged(LaunchableApps.Entry entry, boolean checked);
    }

    private final LayoutInflater inflater;
    private final boolean checkable;
    private final Listener listener;
    private final Set<String> checkedPackages = new HashSet<>();
    private final List<LaunchableApps.Entry> allEntries = new ArrayList<>();
    private final List<LaunchableApps.Entry> visibleEntries = new ArrayList<>();

    public AppListAdapter(Context context, boolean checkable,
                          Set<String> initiallyChecked, Listener listener) {
        this.inflater = LayoutInflater.from(context);
        this.checkable = checkable;
        this.listener = listener;
        if (initiallyChecked != null) {
            checkedPackages.addAll(initiallyChecked);
        }
    }

    public void setEntries(List<LaunchableApps.Entry> entries) {
        allEntries.clear();
        if (entries != null) {
            allEntries.addAll(entries);
        }
        filter("");
    }

    public void filter(String query) {
        visibleEntries.clear();
        visibleEntries.addAll(LaunchableApps.filter(allEntries, query));
        notifyDataSetChanged();
    }

    public void setCheckedPackages(Set<String> packages) {
        checkedPackages.clear();
        if (packages != null) {
            checkedPackages.addAll(packages);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return visibleEntries.size();
    }

    @Override
    public LaunchableApps.Entry getItem(int position) {
        return visibleEntries.get(position);
    }

    @Override
    public long getItemId(int position) {
        return visibleEntries.get(position).packageName.hashCode();
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.app_selection_row, parent, false);
            holder = new ViewHolder();
            holder.icon = convertView.findViewById(R.id.appIcon);
            holder.label = convertView.findViewById(R.id.appLabel);
            holder.checkBox = convertView.findViewById(R.id.appCheckbox);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }
        LaunchableApps.Entry entry = getItem(position);
        holder.entry = entry;
        holder.icon.setImageDrawable(entry.icon);
        holder.label.setText(entry.label);
        holder.checkBox.setVisibility(checkable ? View.VISIBLE : View.GONE);
        holder.checkBox.setChecked(checkable && checkedPackages.contains(entry.packageName));
        holder.checkBox.setClickable(false);
        holder.checkBox.setFocusable(false);
        convertView.setOnClickListener(v -> {
            LaunchableApps.Entry clicked = holder.entry;
            if (clicked == null) {
                return;
            }
            if (checkable) {
                boolean checked = !checkedPackages.contains(clicked.packageName);
                if (checked) {
                    checkedPackages.add(clicked.packageName);
                } else {
                    checkedPackages.remove(clicked.packageName);
                }
                holder.checkBox.setChecked(checked);
                listener.onAppCheckedChanged(clicked, checked);
            } else {
                listener.onAppClicked(clicked);
            }
        });
        return convertView;
    }

    private static final class ViewHolder {
        ImageView icon;
        TextView label;
        CheckBox checkBox;
        LaunchableApps.Entry entry;
    }
}
