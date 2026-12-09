package com.koncodalan.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;
import com.koncodalan.R;

public class AuthBottomSheet extends BottomSheetDialogFragment {

    public interface AuthSuccessListener {
        void onAuthSuccess();
    }

    private AuthSuccessListener listener;
    private GoogleSignInClient googleSignInClient;
    private FirebaseAuth firebaseAuth;
    private View btnGoogleSignIn;
    private String customTitle;
    private String customSubtitle;

    public void setAuthSuccessListener(AuthSuccessListener listener) {
        this.listener = listener;
    }

    public void setCopy(String title, String subtitle) {
        this.customTitle = title;
        this.customSubtitle = subtitle;
    }

    private final ActivityResultLauncher<Intent> signInLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (btnGoogleSignIn != null) btnGoogleSignIn.setEnabled(true);
                if (result.getData() != null) {
                    Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(result.getData());
                    try {
                        GoogleSignInAccount account = task.getResult(ApiException.class);
                        if (account != null && account.getIdToken() != null) {
                            if (btnGoogleSignIn != null) btnGoogleSignIn.setEnabled(false);
                            firebaseAuthWithGoogle(account.getIdToken());
                        }
                    } catch (ApiException e) {
                        // Status 12501 = dibatalkan pengguna; kode lain (mis. 7 jaringan, 10 SHA-1) tampilkan pesan
                        if (e.getStatusCode() != 12501 && isAdded() && getContext() != null) {
                            Toast.makeText(getContext(), "Login Google gagal (kode " + e.getStatusCode() + ")", Toast.LENGTH_SHORT).show();
                        }
                    }
                } else if (result.getResultCode() != Activity.RESULT_CANCELED && isAdded() && getContext() != null) {
                    Toast.makeText(getContext(), "Login Google tidak mengembalikan data akun", Toast.LENGTH_SHORT).show();
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_auth, container, false);
        firebaseAuth = FirebaseAuth.getInstance();

        View btnBack = view.findViewById(R.id.btnBackAuth);
        if (btnBack != null) btnBack.setOnClickListener(v -> dismiss());

        TextView tvTitle = view.findViewById(R.id.tvAuthTitle);
        TextView tvSubtitle = view.findViewById(R.id.tvAuthSubtitle);
        if (customTitle != null) tvTitle.setText(customTitle);
        if (customSubtitle != null) tvSubtitle.setText(customSubtitle);

        GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(getString(R.string.default_web_client_id))
                .requestEmail()
                .build();
        googleSignInClient = GoogleSignIn.getClient(requireActivity(), gso);

        btnGoogleSignIn = view.findViewById(R.id.btnGoogleSignIn);
        btnGoogleSignIn.setOnClickListener(v -> {
            btnGoogleSignIn.setEnabled(false);
            Intent signInIntent = googleSignInClient.getSignInIntent();
            signInLauncher.launch(signInIntent);
        });

        return view;
    }

    private void firebaseAuthWithGoogle(String idToken) {
        AuthCredential credential = GoogleAuthProvider.getCredential(idToken, null);
        firebaseAuth.signInWithCredential(credential)
                .addOnSuccessListener(authResult -> {
                    if (!isAdded() || getContext() == null) return;
                    Toast.makeText(getContext(), "Berhasil login!", Toast.LENGTH_SHORT).show();
                    if (listener != null) listener.onAuthSuccess();
                    dismissAllowingStateLoss();
                })
                .addOnFailureListener(e -> {
                    if (btnGoogleSignIn != null) btnGoogleSignIn.setEnabled(true);
                    if (!isAdded() || getContext() == null) return;
                    Toast.makeText(getContext(), "Auth error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
    }
}