package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.subsonic.models.Share;

public class ShareBottomSheetViewModel extends AndroidViewModel {
    private final SharingRepository sharingRepository;

    private Share share;

    public ShareBottomSheetViewModel(@NonNull Application application) {
        this(application, AppContainer.get().sharing());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    ShareBottomSheetViewModel(@NonNull Application application, SharingRepository sharingRepository) {
        super(application);

        this.sharingRepository = sharingRepository;
    }

    @Nullable
    public Share getShare() {
        return share;
    }

    public void setShare(Share share) {
        this.share = share;
    }

    /** {@code expires} null keeps the link's expiry as the server has it. */
    public void updateShare(String description, @Nullable Long expires, Runnable onAnswered) {
        sharingRepository.updateShare(share.getId(), description, expires, onAnswered);
    }
}
