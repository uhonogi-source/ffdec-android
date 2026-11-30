import java.nio.file.*;
import java.util.jar.*;
import java.io.*;
import jdk.internal.org.objectweb.asm.*;
public class PatchSubstance {
 public static void main(String[] a) throws Exception {
 Path p=Path.of(a[0]), out=Path.of(a[0]+".patched");
 try(JarFile in=new JarFile(p.toFile()); JarOutputStream dest=new JarOutputStream(Files.newOutputStream(out))) {
 var entries=in.entries(); while(entries.hasMoreElements()) { var e=entries.nextElement(); byte[] b=in.getInputStream(e).readAllBytes();
 if(e.getName().equals("org/pushingpixels/substance/internal/ui/SubstanceRootPaneUI.class")) {
 ClassReader r=new ClassReader(b); ClassWriter w=new ClassWriter(0);
 r.accept(new ClassVisitor(Opcodes.ASM8,w) { public MethodVisitor visitMethod(int ac,String n,String d,String s,String[] ex) {
 return new MethodVisitor(Opcodes.ASM8,super.visitMethod(ac,n,d,s,ex)) {
 public void visitMethodInsn(int op,String owner,String name,String desc,boolean itf) {
 if(owner.equals("org/pushingpixels/substance/api/SubstanceLookAndFeel") && name.equals("getTitlePaneComponent")) {owner="dev/flashpocket/desktop/Bootstrap";name="safeTitlePane";}
 super.visitMethodInsn(op,owner,name,desc,itf);
 }}; }},0); b=w.toByteArray();
 }
 dest.putNextEntry(new JarEntry(e.getName()));dest.write(b);dest.closeEntry();
 }} Files.move(out,p,StandardCopyOption.REPLACE_EXISTING);
 }
}
