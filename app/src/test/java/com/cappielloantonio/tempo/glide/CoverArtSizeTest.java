package com.cappielloantonio.tempo.glide;

import static org.junit.Assert.assertEquals;

import com.bumptech.glide.request.target.Target;

import org.junit.Test;

public class CoverArtSizeTest {
    private static final int ORIGINAL = -1;

    @Test
    public void smallViewGetsSmallestSize() {
        assertEquals(300, CoverArtSize.forTarget(137, 137, ORIGINAL));
    }

    @Test
    public void sizeRoundsUpToNextStep() {
        assertEquals(600, CoverArtSize.forTarget(530, 530, ORIGINAL));
    }

    @Test
    public void longerSideDecides() {
        assertEquals(1200, CoverArtSize.forTarget(400, 1080, ORIGINAL));
    }

    @Test
    public void viewLargerThanLargestStepGetsOriginal() {
        assertEquals(ORIGINAL, CoverArtSize.forTarget(1600, 1600, ORIGINAL));
    }

    @Test
    public void settingCapsTheSize() {
        assertEquals(500, CoverArtSize.forTarget(1080, 1080, 500));
    }

    @Test
    public void settingAboveStepDoesNotRaiseIt() {
        assertEquals(300, CoverArtSize.forTarget(137, 137, 500));
    }

    @Test
    public void settingCapsOriginal() {
        assertEquals(500, CoverArtSize.forTarget(1600, 1600, 500));
    }

    @Test
    public void unknownTargetSizeKeepsSetting() {
        assertEquals(500, CoverArtSize.forTarget(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL, 500));
        assertEquals(ORIGINAL, CoverArtSize.forTarget(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL, ORIGINAL));
    }

    @Test
    public void urlGetsSizeAdded() {
        assertEquals("https://h/rest/getCoverArt?u=a&id=al-1&size=600",
                CoverArtSize.withSize("https://h/rest/getCoverArt?u=a&id=al-1", 600));
    }

    @Test
    public void urlSizeIsReplaced() {
        assertEquals("https://h/rest/getCoverArt?u=a&id=al-1&size=300",
                CoverArtSize.withSize("https://h/rest/getCoverArt?u=a&size=500&id=al-1", 300));
    }

    @Test
    public void urlSizeIsRemovedForOriginal() {
        assertEquals("https://h/rest/getCoverArt?u=a&id=al-1",
                CoverArtSize.withSize("https://h/rest/getCoverArt?u=a&size=500&id=al-1", ORIGINAL));
    }

    @Test
    public void idContainingSizeIsUntouched() {
        assertEquals("https://h/rest/getCoverArt?u=a&id=size=9&size=300",
                CoverArtSize.withSize("https://h/rest/getCoverArt?u=a&id=size=9", 300));
    }

    @Test
    public void requestGetsTheSizeForItsView() {
        assertEquals("https://h/rest/getCoverArt?u=a&id=al-1&size=600",
                CoverArtSize.forRequest("https://h/rest/getCoverArt?u=a&id=al-1", 530, 530, ORIGINAL, false));
    }

    @Test
    public void requestIsUnchangedWhenThePlainAddressIsAskedFor() {
        // Data saving falls back to the cache holding covers under the addresses used before.
        assertEquals("https://h/rest/getCoverArt?u=a&size=500&id=al-1",
                CoverArtSize.forRequest("https://h/rest/getCoverArt?u=a&size=500&id=al-1", 530, 530, 500, true));
    }

    @Test
    public void requestOfUnknownSizeKeepsTheCallersSize() {
        // The widget asks for 512 into a target of unknown size, and must not get the original.
        assertEquals("https://h/rest/getCoverArt?u=a&size=512&id=al-1",
                CoverArtSize.forRequest("https://h/rest/getCoverArt?u=a&size=512&id=al-1",
                        Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL, ORIGINAL, false));
    }

    @Test
    public void otherRequestsAreUnchanged() {
        assertEquals("https://radio.example/logo.png",
                CoverArtSize.forRequest("https://radio.example/logo.png", 530, 530, ORIGINAL, false));
    }

    @Test
    public void otherUrlsAreNotCoverArt() {
        assertEquals(false, CoverArtSize.isCoverArtUrl("https://radio.example/logo.png"));
        assertEquals(true, CoverArtSize.isCoverArtUrl("https://h/rest/getCoverArt?u=a&id=al-1"));
    }
}
