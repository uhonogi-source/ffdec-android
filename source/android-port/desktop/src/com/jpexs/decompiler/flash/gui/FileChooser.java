package com.jpexs.decompiler.flash.gui;

import dev.flashpocket.desktop.Bootstrap;
import java.awt.Component;
import java.awt.Dimension;
import java.io.File;
import java.util.ArrayList;
import javax.swing.JComponent;
import javax.swing.filechooser.FileFilter;

/** Forwards FFDec Open/Save operations to Android's Storage Access Framework. */
public class FileChooser {
    public static native String androidFileDialog(int mode, String suggestedName);
    private File currentDirectory;
    private File selectedFile;
    private File[] selectedFiles = new File[0];
    private FileFilter fileFilter;
    private boolean multiSelectionEnabled;
    private int fileSelectionMode;
    private String dialogTitle;
    private Dimension preferredSize = new Dimension(900, 600);

    public FileChooser() { this(null); }
    public FileChooser(String kind) {
        currentDirectory = new File(System.getProperty("user.home", "."));
    }
    public void setCurrentDirectory(File directory) { if (directory != null) currentDirectory = directory; }
    public File getCurrentDirectory() { return currentDirectory; }
    public void setSelectedFile(File file) { selectedFile = file; }
    public File getSelectedFile() { return selectedFile; }
    public File[] getSelectedFiles() { return selectedFiles.clone(); }
    public void setFileFilter(FileFilter filter) { fileFilter = filter; }
    public FileFilter getFileFilter() { return fileFilter; }
    public void addChoosableFileFilter(FileFilter filter) { }
    public void setAcceptAllFileFilterUsed(boolean used) { }
    public void setMultiSelectionEnabled(boolean enabled) { multiSelectionEnabled = enabled; }
    public void setFileHidingEnabled(boolean enabled) { }
    public void setFileSelectionMode(int mode) { fileSelectionMode = mode; }
    public void setDialogTitle(String title) { dialogTitle = title; }
    public void setAccessory(JComponent accessory) { }
    public Dimension getPreferredSize() { return preferredSize; }
    public void setPreferredSize(Dimension size) { if (size != null) preferredSize = size; }
    javax.swing.JFileChooser getSwingChooser() { return null; }

    public int showOpenDialog(Component parent) { return showDialog(false); }
    public int showSaveDialog(Component parent) { return showDialog(true); }

    private int showDialog(boolean save) {
        System.err.println("FFDec SAF dialog requested; save=" + save);
        int mode = save ? 1 : 0;
        if (multiSelectionEnabled) mode |= 2;
        String suggested = selectedFile == null ? null : selectedFile.getName();
        String result = androidFileDialog(mode, suggested);
        if (result == null || result.length() == 0) {
            selectedFile = null;
            selectedFiles = new File[0];
            return 1;
        }
        String[] paths = result.split("\\n", -1);
        ArrayList<File> files = new ArrayList<File>();
        for (String path : paths) if (path.length() > 0) files.add(new File(path));
        if (files.isEmpty()) {
            selectedFile = null;
            selectedFiles = new File[0];
            return 1;
        }
        selectedFiles = files.toArray(new File[files.size()]);
        selectedFile = selectedFiles[0];
        File parentDir = selectedFile.getParentFile();
        if (parentDir != null) currentDirectory = parentDir;
        return 0;
    }
}
