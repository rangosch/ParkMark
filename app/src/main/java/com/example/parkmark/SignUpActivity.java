package com.example.parkmark;

import android.os.Bundle;
import android.util.Patterns;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;

import com.google.firebase.auth.FirebaseAuth;

public class SignUpActivity extends AppCompatActivity {

    private FirebaseAuth auth;
    private EditText editEmail;
    private EditText editPassword;
    private EditText editConfirmPassword;
    private Button buttonSignUp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_sign_up);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main), (v, insets) -> {
                    Insets bars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars());
                    v.setPadding(bars.left, bars.top,
                            bars.right, bars.bottom);
                    return insets;
                });

        auth = FirebaseAuth.getInstance();

        editEmail = findViewById(R.id.editEmail);
        editPassword = findViewById(R.id.editPassword);
        editConfirmPassword = findViewById(R.id.editConfirmPassword);
        buttonSignUp = findViewById(R.id.buttonSignUp);

        buttonSignUp.setOnClickListener(v -> registerUser());

        findViewById(R.id.buttonGoToLogin)
                .setOnClickListener(v -> finish());
    }

    private void registerUser() {

        String email = editEmail.getText().toString().trim();
        String password = editPassword.getText().toString();
        String confirmPassword = editConfirmPassword.getText().toString();

        // Validate email
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            editEmail.setError("Enter a valid email address");
            return;
        }

        // Validate password
        if (password.length() < 8) {
            editPassword.setError("Use at least 8 characters");
            return;
        }

        // Check that passwords match
        if (!password.equals(confirmPassword)) {
            editConfirmPassword.setError("Passwords do not match");
            return;
        }

        buttonSignUp.setEnabled(false);

        // Create Firebase account
        auth.createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(this, task -> {

                    buttonSignUp.setEnabled(true);

                    if (task.isSuccessful()) {

                        Toast.makeText(this,
                                "Account created successfully!",
                                Toast.LENGTH_SHORT).show();

                        auth.signOut();
                        finish();

                    } else {

                        Toast.makeText(this,
                                "Unable to create account. Please try again.",
                                Toast.LENGTH_LONG).show();
                    }
                });
    }
}