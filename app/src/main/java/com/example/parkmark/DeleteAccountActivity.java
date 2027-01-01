package com.example.parkmark;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.parkmark.data.ParkRepository;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class DeleteAccountActivity extends AppCompatActivity {

    private FirebaseAuth auth;
    private FirebaseUser user;
    private ParkRepository repository;
    private EditText password;
    private EditText confirmation;
    private Button deleteButton;
    private Button backButton;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        auth = FirebaseAuth.getInstance();
        user = auth.getCurrentUser();

        if (user == null || !user.isEmailVerified()) {
            openLogin();
            return;
        }

        repository = ParkRepository.get(this);
        setContentView(R.layout.activity_delete_account);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        password = findViewById(R.id.editDeletePassword);
        confirmation = findViewById(R.id.editDeleteConfirmation);
        deleteButton = findViewById(R.id.buttonDeleteAccount);
        backButton = findViewById(R.id.backButton);
        ((TextView) findViewById(R.id.accountEmail)).setText(user.getEmail());

        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateButton();
            }
            @Override public void afterTextChanged(Editable editable) { }
        };
        password.addTextChangedListener(watcher);
        confirmation.addTextChangedListener(watcher);

        backButton.setOnClickListener(v -> { if (!busy) finish(); });
        deleteButton.setOnClickListener(v -> deleteAccount());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (!busy) finish(); }
        });
        updateButton();
    }

    private void updateButton() {
        deleteButton.setEnabled(!busy
                && "DELETE".equals(confirmation.getText().toString())
                && password.length() > 0);
    }

    private void setBusy(boolean value) {
        busy = value;
        backButton.setEnabled(!value);
        password.setEnabled(!value);
        confirmation.setEnabled(!value);
        deleteButton.setText(value ? "Deleting account…" : "Delete account permanently");
        updateButton();
    }

    private void deleteAccount() {
        if (busy || !repository.ownsCurrentUser()
                || !"DELETE".equals(confirmation.getText().toString())
                || password.length() == 0 || user.getEmail() == null) return;

        setBusy(true);
        user.reauthenticate(EmailAuthProvider.getCredential(
                user.getEmail(), password.getText().toString()
        )).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                setBusy(false);
                password.setError("Could not authenticate. Check your password and connection.");
                return;
            }

            password.setText("");
            // Delete the cloud copy first, while the account can still authorize it.
            com.example.parkmark.util.ParkingCloud.deleteAll(user.getUid()).continueWithTask(parkings -> {
                if (!parkings.isSuccessful()) return parkings;
                return com.example.parkmark.util.VehicleCloud.delete(user.getUid());
            }).addOnCompleteListener(cloudTask -> {
                if (!cloudTask.isSuccessful()) {
                    setBusy(false);
                    message("Could not delete your cloud data. Check your connection and try again.");
                    return;
                }
                deleteLocalDataAndAccount();
            });
        });
    }

    private void deleteLocalDataAndAccount() {
        repository.clearAccountData(error -> {
            if (error != null) {
                setBusy(false);
                message("Could not remove all local data. Please try again.");
                return;
            }

            user.delete().addOnCompleteListener(deleteTask -> {
                if (deleteTask.isSuccessful()) {
                    repository.releaseAccount();
                    FirebaseUser current = auth.getCurrentUser();
                    if (current != null && user.getUid().equals(current.getUid())) {
                        auth.signOut();
                    }
                    message("Account deleted successfully.");
                    openLogin();
                } else {
                    repository.resumeAccount();
                    setBusy(false);
                    message("Local data was removed, but the account could not be deleted. Please try again.");
                }
            });
        });
    }

    private void message(String text) {
        Toast.makeText(getApplicationContext(), text, Toast.LENGTH_LONG).show();
    }

    private void openLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
