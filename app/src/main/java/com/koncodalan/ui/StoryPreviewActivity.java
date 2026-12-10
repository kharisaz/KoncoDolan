package com.koncodalan.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.koncodalan.R;

public class StoryPreviewActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri imageUri = getIntent().getData();
        if (imageUri == null) {
            finish();
            return;
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_story_preview);
        View root = findViewById(R.id.storyRoot);
        int padding = root.getPaddingLeft();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(padding + bars.left, padding + bars.top,
                    padding + bars.right, padding + bars.bottom);
            return insets;
        });
        String caption = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        ImageView image = findViewById(R.id.storyImage);
        image.setImageURI(imageUri);
        findViewById(R.id.storyBack).setOnClickListener(v -> finish());
        findViewById(R.id.shareStoryImage).setOnClickListener(v -> {
            Intent share = new Intent(Intent.ACTION_SEND).setType("image/png");
            share.putExtra(Intent.EXTRA_STREAM, imageUri);
            share.putExtra(Intent.EXTRA_TEXT, caption);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, getString(R.string.story_png)));
        });
        findViewById(R.id.shareStoryText).setOnClickListener(v -> {
            Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, caption);
            startActivity(Intent.createChooser(share, getString(R.string.story_text)));
        });
    }
}
