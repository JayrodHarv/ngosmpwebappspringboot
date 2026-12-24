package com.jayrodharv.ngosmpwebappspringboot.profile;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ProfileForm(
        @NotBlank(message = "Enter a display name.")
        @Size(max = 50, message = "Display names can have up to 50 characters.")
        @Pattern(regexp = "[^\\p{Cc}]*", message = "Remove control characters from your display name.") String displayName,
        @Pattern(regexp = "[A-Za-z0-9_]{0,16}", message = "Use up to 16 letters, numbers or underscores for your Minecraft name.") String minecraftName,
        @Size(max = 500, message = "Keep your bio to 500 characters or fewer.") String bio,
        @Min(1) @Max(12) int banner,
        Boolean removePicture) {
    public ProfileForm {
        removePicture = Boolean.TRUE.equals(removePicture);
        displayName = clean(displayName);
        minecraftName = clean(minecraftName);
        bio = clean(bio).replace("\r\n", "\n");
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
