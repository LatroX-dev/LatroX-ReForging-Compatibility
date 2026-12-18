package net.latrox.reforging.occultismsync;

import java.util.*;

/** Strict bounded ordered snapshot assembly; contains no game/client references. */
public final class SnapshotAssembly<T> {
 public static final int MAX_ROWS=65536, MAX_PARTS=4096, MAX_PART_BYTES=393216, MAX_PART_ROWS=64;
 private long generation;
 private int parts, total, next;
 private ArrayList<T> rows;
 public static void validate(int part,int parts,int total,int entries,int bytes){
  if(parts<1||parts>MAX_PARTS||part<0||part>=parts||total<0||total>MAX_ROWS||entries<0||entries>MAX_PART_ROWS||bytes<0||bytes>MAX_PART_BYTES)
   throw new IllegalArgumentException("Invalid bounded Occultism Battlefield snapshot header");
 }
 public List<T> accept(long generation,int part,int parts,int total,List<T> incoming){
  validate(part,parts,total,incoming.size(),0);
  if(part==0){
   if(rows!=null)throw new IllegalStateException("Incomplete Battlefield snapshot was replaced");
   this.generation=generation;this.parts=parts;this.total=total;this.next=0;this.rows=new ArrayList<>(total);
  }
  if(rows==null||this.generation!=generation||this.parts!=parts||this.total!=total||next!=part)
   throw new IllegalStateException("Out-of-order Battlefield snapshot");
  if(rows.size()+incoming.size()>total)throw new IllegalStateException("Battlefield snapshot exceeds advertised count");
  rows.addAll(incoming);next++;
  if(next<parts)return null;
  if(rows.size()!=total)throw new IllegalStateException("Incomplete Battlefield recipe count");
  var result=List.copyOf(rows);reset();return result;
 }
 public void reset(){rows=null;next=parts=total=0;generation=0;}
}
