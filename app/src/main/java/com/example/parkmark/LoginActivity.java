package com.example.parkmark;

import android.content.Intent;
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

public class LoginActivity extends AppCompatActivity {

    private FirebaseAuth auth;
    private EditText editEmail;
    private EditText editPassword;
    private Button buttonLogin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_login);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main), (v, insets) -> {
                    Insets bars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars());

                    v.setPadding(
                            bars.left,
                            bars.top,
                            bars.right,
                            bars.bottom
                    );

                    return insets;
                });

        // Initialize Firebase Authentication
        auth = FirebaseAuth.getInstance();

        // Connect XML elements
        editEmail = findViewById(R.id.editEmail);
        editPassword = findViewById(R.id.editPassword);
        buttonLogin = findViewById(R.id.buttonLogin);

        // Sign in
        buttonLogin.setOnClickListener(v -> loginUser());

        // Open sign up screen
        findViewById(R.id.buttonCreateAccount)
                .setOnClickListener(v -> {
                    Intent intent = new Intent(
                            LoginActivity.this,
                            SignUpActivity.class
                    );

                    startActivity(intent);
                });

        // Open forgot password screen
        findViewById(R.id.textForgotPassword)
                .setOnClickListener(v -> {
                    Intent intent = new Intent(
                            LoginActivity.this,
                            ForgotPasswordActivity.class
                    );

                    intent.putExtra(
                            "email",
                            editEmail.getText().toString().trim()
                    );

                    startActivity(intent);
                });
    }

    @Override
    protected void onStart() {
        super.onStart();

        // Keep the user signed in
        if (auth.getCurrentUser() != null) {
            openMainActivity();
        }
    }

    private void loginUser() {

        String email = editEmail.getText().toString().trim();
        String password = editPassword.getText().toString();

        // Validate email
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            editEmail.setError("Enter a valid email address");
            editEmail.requestFocus();
            return;
        }

        // Validate password
        if (password.isEmpty()) {
            editPassword.setError("Enter your password");
            editPassword.requestFocus();
            return;
        }

        // Prevent multiple login requests
        buttonLogin.setEnabled(false);

        // Authenticate user
        auth.signInWithEmailAndPassword(email, password)
                .addOnCompleteListener(this, task -> {

                    buttonLogin.setEnabled(true);

                    if (task.isSuccessful()) {

                        openMainActivity();

                    } else {

                        Toast.makeText(
                                this,
                                "Unable to sign in. Check your credentials and connection.",
                                Toast.LENGTH_LONG
                        ).show();
                    }
                });
    }

    private void openMainActivity() {

        Intent intent = new Intent(
                LoginActivity.this,
                MainActivity.class
        );

        intent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
        );

        startActivity(intent);
        finish();
    }
}