package com.example.parkmark;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.example.parkmark.data.ParkRepository;
import com.example.parkmark.util.VehicleCatalog;
import com.example.parkmark.util.VehicleCloud;
import com.example.parkmark.util.VehicleStore;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class MyVehiclesActivity extends AppCompatActivity {
    public static final String EXTRA_ADD = "add_vehicle";
    private VehicleStore store;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try { store = new VehicleStore(this, ParkRepository.get(this)); }
        catch (IllegalStateException e) { finish(); return; }
        setContentView(R.layout.activity_my_vehicles);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.vehiclesRoot), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        findViewById(R.id.vehiclesBack).setOnClickListener(v -> finish());
        findViewById(R.id.vehiclesAdd).setOnClickListener(v -> startAdd());
        render();
        if (saved == null && getIntent().getBooleanExtra(EXTRA_ADD, false)) startAdd();
    }

    @Override protected void onStart() {
        super.onStart();
        if (store != null) VehicleCloud.listen(this, store, this::render);
    }

    @Override protected void onResume() {
        super.onResume();
        if (store != null && !store.available()) finish();
    }

    private void message(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    private void render() {
        if (!store.available()) { finish(); return; }
        List<VehicleStore.Vehicle> all = store.list();
        VehicleStore.Vehicle preferred = store.defaultVehicle();
        ((TextView) findViewById(R.id.vehiclesCount)).setText(getString(R.string.vehicles_count, all.size(), VehicleStore.MAX));
        findViewById(R.id.vehiclesEmpty).setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
        findViewById(R.id.vehiclesAdd).setEnabled(all.size() < VehicleStore.MAX);
        LinearLayout rows = findViewById(R.id.vehicleRows);
        rows.removeAllViews();
        for (VehicleStore.Vehicle item : all) {
            View row = getLayoutInflater().inflate(R.layout.row_saved_vehicle, rows, false);
            ((TextView) row.findViewById(R.id.vehicleRowTitle)).setText(item.title());
            ((TextView) row.findViewById(R.id.vehicleRowDetails)).setText(item.color);
            TextView defaultButton = row.findViewById(R.id.vehicleRowDefault);
            boolean isDefault = preferred != null && preferred.id.equals(item.id);
            defaultButton.setText(isDefault ? R.string.vehicles_default : R.string.vehicles_set_default);
            defaultButton.setEnabled(!isDefault);
            defaultButton.setOnClickListener(v -> { store.setDefault(item.id); render(); });
            row.findViewById(R.id.vehicleRowEdit).setOnClickListener(v -> showForm(item));
            row.findViewById(R.id.vehicleRowRemove).setOnClickListener(v ->
                    new MaterialAlertDialogBuilder(this).setTitle(R.string.vehicles_remove_title).setMessage(R.string.vehicles_remove_body)
                            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.vehicles_remove, (d, w) -> {
                                try { store.remove(item.id); render(); } catch (Exception e) { message("Could not remove vehicle."); }
                            }).show());
            rows.addView(row);
        }
    }

    private void startAdd() {
        if (!store.available() || store.list().size() >= VehicleStore.MAX) return;
        if (store.noticeAccepted()) { showForm(null); return; }
        View content = getLayoutInflater().inflate(R.layout.dialog_vehicle_notice, null);
        AlertDialog notice = new MaterialAlertDialogBuilder(this)
                .setBackground(ContextCompat.getDrawable(this, R.drawable.bg_parking_ai_dialog)).setView(content).create();
        content.findViewById(R.id.vehicleNoticeCancel).setOnClickListener(v -> notice.dismiss());
        content.findViewById(R.id.vehicleNoticeContinue).setOnClickListener(v -> { notice.dismiss(); showForm(null); });
        notice.show();
    }

    private void showForm(VehicleStore.Vehicle existing) {
        View content = getLayoutInflater().inflate(R.layout.dialog_add_vehicle, null);
        AutoCompleteTextView make = content.findViewById(R.id.vehicleMake), model = content.findViewById(R.id.vehicleModel);
        EditText year = content.findViewById(R.id.vehicleYear);
        Spinner color = content.findViewById(R.id.vehicleColor);
        View lookup = content.findViewById(R.id.vehicleLookup);
        TextView status = content.findViewById(R.id.vehicleCatalogStatus);
        ArrayAdapter<String> colors = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, VehicleStore.COLORS);
        colors.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        color.setAdapter(colors);
        color.setSelection(VehicleStore.COLORS.length - 1);
        if (existing != null) {
            make.setText(existing.make);
            model.setText(existing.model);
            year.setText(existing.year);
            int colorIndex = java.util.Arrays.asList(VehicleStore.COLORS).indexOf(existing.color);
            if (colorIndex >= 0) color.setSelection(colorIndex);
        }
        class CatalogState {
            Map<String, Integer> makes = Collections.emptyMap();
            List<String> models = Collections.emptyList();
            String queriedMake = "", queriedYear = "";
            int requestId;
        }
        CatalogState catalog = new CatalogState();
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(existing == null ? R.string.vehicles_add : R.string.vehicles_edit).setView(content)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.vehicles_save, null).create();
        dialog.show();
        VehicleCatalog.IO.execute(() -> {
            try {
                Map<String, Integer> fetched = VehicleCatalog.makes(getApplicationContext());
                runOnUiThread(() -> {
                    if (!dialog.isShowing() || isFinishing() || isDestroyed()) return;
                    catalog.makes = fetched;
                    make.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, new ArrayList<>(fetched.keySet())));
                    status.setVisibility(View.GONE);
                });
            } catch (Exception e) { runOnUiThread(() -> { if (dialog.isShowing() && !isDestroyed()) status.setVisibility(View.GONE); }); }
        });
        lookup.setOnClickListener(v -> {
            String brand = make.getText().toString().trim(), y = year.getText().toString().trim();
            Integer makeId = catalog.makes.get(brand);
            if (!VehicleStore.validYear(y)) { year.setError("Enter a valid year or leave blank."); return; }
            if (makeId == null) { status.setText(R.string.vehicles_select_make); status.setVisibility(View.VISIBLE); return; }
            int ticket = ++catalog.requestId;
            lookup.setEnabled(false); status.setText(R.string.vehicles_loading_models); status.setVisibility(View.VISIBLE);
            VehicleCatalog.IO.execute(() -> {
                List<String> result;
                try { result = VehicleCatalog.models(getApplicationContext(), makeId, y); }
                catch (Exception e) { result = Collections.emptyList(); }
                List<String> found = result;
                runOnUiThread(() -> {
                    if (!dialog.isShowing() || isDestroyed() || ticket != catalog.requestId) return;
                    lookup.setEnabled(true);
                    if (!brand.equalsIgnoreCase(make.getText().toString().trim()) || !y.equals(year.getText().toString().trim())) {
                        status.setText(R.string.vehicles_select_make); status.setVisibility(View.VISIBLE); return;
                    }
                    catalog.models = found; catalog.queriedMake = brand; catalog.queriedYear = y;
                    model.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, found));
                    status.setText(R.string.vehicles_manual);
                    status.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
                    if (!found.isEmpty()) { model.requestFocus(); model.showDropDown(); }
                });
            });
        });
        make.setOnItemClickListener((parent, view, position, id) -> lookup.performClick());
        model.setOnFocusChangeListener((v, focus) -> { if (focus && !catalog.models.isEmpty()) model.showDropDown(); });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = make.getText().toString().trim(), b = model.getText().toString().trim(), y = year.getText().toString().trim();
            if (!VehicleStore.validName(a)) { make.setError("Enter a valid make."); return; }
            if (!VehicleStore.validName(b)) { model.setError("Enter a valid model."); return; }
            if (!VehicleStore.validYear(y)) { year.setError("Enter a valid year or leave blank."); return; }
            boolean match = a.equalsIgnoreCase(catalog.queriedMake) && y.equals(catalog.queriedYear)
                    && catalog.models.stream().anyMatch(name -> name.equalsIgnoreCase(b));
            if (existing != null && existing.catalogMatch && a.equalsIgnoreCase(existing.make)
                    && b.equalsIgnoreCase(existing.model) && y.equals(existing.year)) match = true;
            try {
                String selectedColor = color.getSelectedItem().toString();
                if (existing == null) store.add(a, b, y, selectedColor, match);
                else store.update(existing.id, a, b, y, selectedColor, match);
                dialog.dismiss(); render();
                if (existing == null && getIntent().getBooleanExtra(EXTRA_ADD, false)) { setResult(RESULT_OK); finish(); }
            } catch (Exception e) { message(e instanceof IllegalArgumentException ? e.getMessage() : "Could not save vehicle."); }
        });
    }
}
