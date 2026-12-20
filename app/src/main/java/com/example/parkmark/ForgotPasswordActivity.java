package com.example.parkmark;

import android.os.Bundle;
import android.util.Patterns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;

public class ForgotPasswordActivity extends AppCompatActivity {

    private FirebaseAuth auth;
    private EditText editEmail;
    private Button buttonResetPassword;
    private TextView textResetStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_forgot_password);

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
        buttonResetPassword = findViewById(R.id.buttonResetPassword);
        textResetStatus = findViewById(R.id.textResetStatus);

        // Retrieve email from LoginActivity
        String email = getIntent().getStringExtra("email");

        if (email != null && savedInstanceState == null) {
            editEmail.setText(email);
        }

        buttonResetPassword.setOnClickListener(v -> resetPassword());

        findViewById(R.id.buttonGoToLogin)
                .setOnClickListener(v -> finish());
    }

    private void resetPassword() {

        String email = editEmail.getText().toString().trim();

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            editEmail.setError("Enter a valid email address");
            editEmail.requestFocus();
            return;
        }

        buttonResetPassword.setEnabled(false);
        textResetStatus.setVisibility(View.VISIBLE);
        textResetStatus.setText("Sending reset link...");

        auth.sendPasswordResetEmail(email)
                .addOnCompleteListener(this, task -> {

                    buttonResetPassword.setEnabled(true);

                    if (task.isSuccessful()
                            || task.getException() instanceof
                            FirebaseAuthInvalidUserException) {

                        textResetStatus.setText(
                                "If an account exists, a password reset link will be sent. Check your inbox."
                        );

                    } else {

                        textResetStatus.setText(
                                "Unable to process request. Please try again."
                        );
                    }
                });
    }
}