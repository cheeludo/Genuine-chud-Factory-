package net.gallerytheater.client;

import java.util.List;

/** Windows' own "choose a folder" window, opened through PowerShell (the stand-in when the game's can't be shown). */
public final class WindowsFolderWindow {
    private WindowsFolderWindow() {
    }

    /** The command: it prints the chosen folder's path (nothing if you cancel). */
    public static List<String> command(String title, String from) {
        String script = "[Console]::OutputEncoding = [Text.Encoding]::UTF8; Add-Type -AssemblyName System.Windows.Forms; "
            + "$d = New-Object System.Windows.Forms.FolderBrowserDialog; $d.Description = '" + quote(title) + "'; $d.SelectedPath = '" + quote(from) + "'; "
            + "$o = New-Object System.Windows.Forms.Form; $o.TopMost = $true; "
            + "if ($d.ShowDialog($o) -eq 'OK') { [Console]::Out.Write($d.SelectedPath) }";
        return List.of("powershell.exe", "-NoProfile", "-STA", "-Command", script);
    }

    /** Text inside a PowerShell '...' string: a ' is written twice; line breaks have no place in a title or path. */
    public static String quote(String s) {
        return s == null ? "" : s.replace("'", "''").replace("\r", " ").replace("\n", " ");
    }
}
