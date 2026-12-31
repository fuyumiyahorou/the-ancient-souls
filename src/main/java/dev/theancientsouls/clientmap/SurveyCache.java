package dev.theancientsouls.clientmap;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.gui.GuiGraphics;
import org.slf4j.Logger;
import static dev.theancientsouls.clientmap.SurveyTile.*;
import static dev.theancientsouls.clientmap.MapSurvey.Pin;

/** One dimension of one player. Only immutable snapshots travel to the serial file worker.
 * A read is installed by its initiating session, never posted back into a later world. */
final class SurveyCache {
    private static final Logger LOG=LogUtils.getLogger();
    private static final int LIMIT_TILES=48, MAX_READS=12;
    private final Long2ObjectLinkedOpenHashMap<SurveyTile> sheets=new Long2ObjectLinkedOpenHashMap<>();
    private final Long2ObjectOpenHashMap<SurveyRaster> textures=new Long2ObjectOpenHashMap<>();
    private final LongLinkedOpenHashSet absent=new LongLinkedOpenHashSet();
    private final Map<Long,CompletableFuture<SurveyTile>> reads=new LinkedHashMap<>();
    private final int[] distance=new int[(SIZE+2*FADE)*(SIZE+2*FADE)];
    private final SurveyFiles files;
    private final boolean pinsOnly;
    private final ExecutorService worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAX_READS+4),r->{
                var thread=new Thread(r,"TAS map cache");
                thread.setDaemon(true);
                return thread;
            });
    private CompletableFuture<List<Pin>> loading;
    private CompletableFuture<Boolean> writing;
    private SurveyTile saving;
    private long savingRevision, pinRevision, pinSaved;
    private List<Pin> pins=List.of();
    private int initialTextures;
    private static final int BACKOFF=60;
    private final Map<Long,Long> retries=new LinkedHashMap<>();
    private final Map<Long,Long> writeRetries=new HashMap<>();
    private long readPinsAt, writePinsAt;
    private boolean pinsReady;

    SurveyCache(SurveyFiles files,boolean pinsOnly) {
        this.files=files;
        this.pinsOnly=pinsOnly;
        loading=CompletableFuture.supplyAsync(this::readPins,worker);
    }

    boolean ready() { return loading==null || readPinsAt!=0; }
    boolean delayed(int rx,int rz) { return retries.containsKey(key(rx,rz)); }
    List<Pin> pins() { return pins; }
    int pending() { return reads.size()+(loading==null?0:1)+(writing==null?0:1); }
    int textures() { return textures.size(); }
    int regions() { return sheets.size(); }
    SurveyTile get(int x,int z) { return sheets.get(key(x>>8,z>>8)); }

    private static boolean valid(Pin pin) {
        String name=pin.name();
        return pin.id()>0 && inBounds(pin.x(),pin.z()) && pin.icon()>=0 && pin.icon()<5
                && !name.isBlank() && name.length()<=32
                && name.codePoints().noneMatch(c->Character.isISOControl(c) || c=='§'
                || Character.getType(c)==Character.SURROGATE || Character.getType(c)==Character.FORMAT
                || Character.getType(c)==Character.LINE_SEPARATOR || Character.getType(c)==Character.PARAGRAPH_SEPARATOR);
    }

    private List<Pin> readPins() {
        try {
            var decoded=files.pins(SurveyCache::parsePins);
            return decoded==null ? List.of() : decoded;
        } catch (IOException|SecurityException e) {
            LOG.warn("Map markers unavailable, retrying without enabling edits",e);
            return null;
        }
    }

    private static List<Pin> parsePins(byte[] bytes) throws IOException {
        var in=new DataInputStream(new ByteArrayInputStream(bytes));
        int count=in.readUnsignedShort();
        if (count>256) throw new IOException("Bad marker count");
        var list=new ArrayList<Pin>();
        var ids=new HashSet<Integer>();
        for (int i=0;i<count;i++) {
            var pin=new Pin(in.readInt(),in.readInt(),in.readInt(),in.readUnsignedByte(),in.readUTF());
            if (!valid(pin) || !ids.add(pin.id())) throw new IOException("Bad personal marker");
            list.add(pin);
        }
        if (in.available()!=0) throw new IOException("Trailing marker bytes");
        return List.copyOf(list);
    }

    private boolean writePins(List<Pin> snapshot) {
        try {
            var bytes=new ByteArrayOutputStream();
            var out=new DataOutputStream(bytes);
            out.writeShort(snapshot.size());
            for (var pin:snapshot) {
                out.writeInt(pin.id());
                out.writeInt(pin.x());
                out.writeInt(pin.z());
                out.writeByte(pin.icon());
                out.writeUTF(pin.name());
            }
            files.pins(bytes.toByteArray());
            return true;
        } catch (IOException|SecurityException e) {
            LOG.warn("Could not save map markers",e);
            return false;
        }
    }

    boolean edit(int id,Pin pin) {
        if (!pinsReady) return false;
        var copy=new ArrayList<>(pins);
        if (pin!=null && !valid(pin)) return false;
        if (id==0) {
            if (pin==null || copy.size()>=256) return false;
            var ids=new HashSet<Integer>();
            for (var p:pins) ids.add(p.id());
            int next=1;
            while (ids.contains(next)) next++;
            copy.add(new Pin(next,pin.x(),pin.z(),pin.icon(),pin.name()));
        } else {
            int i=0;
            while (i<copy.size() && copy.get(i).id()!=id) i++;
            if (i==copy.size()) return false;
            if (pin==null) copy.remove(i);
            else copy.set(i,pin);
        }
        pins=List.copyOf(copy);
        pinRevision++;
        return true;
    }

    SurveyTile request(int rx,int rz,boolean create) {
        if (pinsOnly) return null;
        if (rx<(-LIMIT>>8)||rx>((LIMIT-1)>>8)||rz<(-LIMIT>>8)||rz>((LIMIT-1)>>8)) return null;
        long key=key(rx,rz);
        var sheet=sheets.getAndMoveToLast(key);
        if (sheet!=null) return sheet;
        if (absent.contains(key)) {
            if (!create || !room()) return null;
            absent.remove(key);
            sheet=new SurveyTile(rx,rz);
            sheets.put(key,sheet);
            return sheet;
        }
        if (!retries.containsKey(key) && reads.size()<MAX_READS && !reads.containsKey(key)) {
            reads.put(key,CompletableFuture.supplyAsync(()->{
                try { return files.load(rx,rz); }
                catch (IOException|SecurityException e) {
                    throw new CompletionException(e);
                }
            },worker));
        }
        return null;
    }

    private boolean room() {
        if (sheets.size()<LIMIT_TILES) return true;
        // Never evict a dirty tile. Under I/O pressure defer new requests and drain writes first.
        for (var sheet:sheets.values()) {
            if (sheet.saved!=sheet.revision) continue;
            long key=key(sheet.x,sheet.z);
            var texture=textures.remove(key);
            if (texture!=null) texture.release();
            sheets.remove(key);
            seam(sheet);
            return true;
        }
        return false;
    }

    private void seam(SurveyTile tile) {
        int x=tile.x<<8,z=tile.z<<8;
        dirty(x-FADE,z-FADE,x+SIZE+FADE,z+SIZE+FADE);
    }

    void dirty(int x0,int z0,int x1,int z1) {
        for (int z=z0>>8;z<=((z1-1)>>8);z++) for (int x=x0>>8;x<=((x1-1)>>8);x++) {
            var raster=textures.get(key(x,z));
            if (raster!=null) raster.dirty(x0,z0,x1,z1);
        }
    }

    void draw(GuiGraphics g,int rx,int rz,int x,int y,int zoom) {
        var sheet=request(rx,rz,false);
        if (sheet==null || sheet.known.isEmpty()) return;
        long key=key(rx,rz);
        var raster=textures.get(key);
        if (raster==null) {
            if (initialTextures>=2) return;
            initialTextures++;
            raster=new SurveyRaster(sheet);
            textures.put(key,raster);
        }
        if (raster.upload(distance)) MapSurvey.uploads++;
        raster.draw(g,x,y,zoom);
    }

    private boolean write(SurveyTile snapshot) {
        try { files.save(snapshot); return true; }
        catch (IOException|SecurityException e) {
            LOG.warn("Could not save map sheet {},{}",snapshot.x,snapshot.z,e);
            return false;
        }
    }

    private void finish(long tick) {
        if (writing.join()) {
            if (saving==null) pinSaved=savingRevision;
            else saving.saved=savingRevision;
        } else if (saving==null) writePinsAt=tick+BACKOFF;
        else writeRetries.put(key(saving.x,saving.z),tick+BACKOFF);
        writing=null;
        saving=null;
    }

    void tick(long tick) {
        initialTextures=0;
        if (!pinsReady && loading==null && tick>=readPinsAt)
            loading=CompletableFuture.supplyAsync(this::readPins,worker);
        if (loading!=null && loading.isDone()) {
            var decoded=loading.join();
            loading=null;
            if (decoded==null) readPinsAt=tick+BACKOFF;
            else {
                pins=decoded;
                pinsReady=true;
            }
            // Prime a few pinned sheets on reentry without touching the world.
            int count=0;
            for (var p:pins) {
                if (++count>8) break;
                request(p.x()>>8,p.z()>>8,false);
            }
        }
        // Retrying one sheet per tick leaves room for new reads, even under persistent I/O failures.
        if (!retries.isEmpty() && reads.size()<MAX_READS) {
            var retry=retries.entrySet().iterator().next();
            if (tick>=retry.getValue()) {
                long address=retry.getKey();
                retries.remove(address);
                request((int)(address>>32),(int)address,false);
            }
        }
        var it=reads.entrySet().iterator();
        while (it.hasNext()) {
            var entry=it.next();
            if (!entry.getValue().isDone()) break;
            long key=entry.getKey();
            SurveyTile loaded;
            try { loaded=entry.getValue().join(); }
            catch (CompletionException failure) {
                LOG.warn("Cannot read sheet {},{}; deferring", (int)(key>>32),(int)key,failure.getCause());
                if (retries.size()>=MAX_READS) retries.remove(retries.keySet().iterator().next());
                retries.put(key,tick+BACKOFF);
                it.remove();
                continue;
            }
            if (loaded==null) {
                if (absent.size()>=512) absent.removeFirstLong();
                absent.add(key);
            } else {
                if (!room()) break;
                sheets.put(key,loaded);
                seam(loaded);
            }
            it.remove();
        }
        if (writing!=null && writing.isDone()) finish(tick);
        if (writing!=null) return;
        if (pinSaved!=pinRevision && tick>=writePinsAt) {
            savingRevision=pinRevision;
            var snapshot=pins;
            writing=CompletableFuture.supplyAsync(()->writePins(snapshot),worker);
        } else if (tick%100==0 || sheets.size()>=LIMIT_TILES-4) {
            for (var tile:sheets.values()) {
                if (tile.revision==tile.saved) continue;
                long key=key(tile.x,tile.z);
                if (tick<writeRetries.getOrDefault(key,0L)) continue;
                writeRetries.remove(key);
                saving=tile;
                savingRevision=tile.revision;
                var snapshot=tile.snapshot();
                writing=CompletableFuture.supplyAsync(()->write(snapshot),worker);
                break;
            }
        }
    }

    void close() {
        try {
            if (writing!=null) finish(0);
            // FIFO barrier: finish all reads/writes before a new session can open this directory.
            CompletableFuture.runAsync(()->{
                int failed=0;
                if (pinRevision!=pinSaved && !writePins(pins) && !writePins(pins)) failed++;
                for (var tile:sheets.values()) {
                    if (tile.revision!=tile.saved && !write(tile) && !write(tile)) failed++;
                }
                if (failed!=0) LOG.error("Closing with {} unsaved map files after retry; previous files retained",failed);
            },worker).join();
        } catch (CompletionException e) { LOG.warn("Map cache shutdown failed",e); }
        finally {
            worker.shutdown();
            for (var texture:textures.values()) texture.release();
            textures.clear();
            sheets.clear();
            absent.clear();
            reads.clear();
            retries.clear();
            writeRetries.clear();
            pins=List.of();
        }
    }
}
