package net.gallerytheater.mixin;

import net.gallerytheater.client.DropImport;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Files dropped on the game window while you're just playing, or on the pause menu (where the game lands when you
 * switch to your files to drag them): the game ignores those, so the mod takes them (pictures to the gallery, videos to
 * the videos folder). Drops on any other screen go where they always went (the mod's own screens take theirs there).
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onDrop", at = @At("HEAD"), cancellable = true)
    private void gallerytheater$takeDrop(long window, List<String> names, CallbackInfo ci) {
        if (DropImport.takeDrop(names)) ci.cancel();
    }
}
