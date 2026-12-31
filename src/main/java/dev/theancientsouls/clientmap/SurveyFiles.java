package dev.theancientsouls.clientmap;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.*;
import static dev.theancientsouls.clientmap.SurveyTile.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Worker-thread-only storage. All path components below gameDirectory are local constants,
 * hexadecimal digests or bounded integers, never a raw server address, dimension id or label. */
final class SurveyFiles {
    static final int SHEET=0x5441534d, PINS=0x54415350;
    private static final int VERSION=1, MASK=AREA/8, MAX=MASK+3*AREA+64, FILE_LIMIT=MAX+4096;
    private final Path root;
    private final String player, dimension;

    SurveyFiles(Path root,String identity,String location) {
        this.root=root;
        player=digest(identity);
        dimension=digest(location);
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private Path path(String file) throws IOException {
        Path dir=root.toRealPath();
        for (String part:new String[]{"the_ancient_souls","maps",player,dimension}) {
            dir=dir.resolve(part);
            if (!Files.exists(dir,NOFOLLOW_LINKS)) {
                try { Files.createDirectory(dir); }
                catch (FileAlreadyExistsException raced) { /* Validate the winner below. */ }
            }
            if (!Files.isDirectory(dir,NOFOLLOW_LINKS) || !dir.toRealPath().equals(dir))
                throw new IOException("Unsafe map directory");
        }
        var result=dir.resolve(file);
        if (Files.exists(result,NOFOLLOW_LINKS) && !Files.isRegularFile(result,NOFOLLOW_LINKS))
            throw new IOException("Unsafe map file");
        return result;
    }

    private static String file(int x,int z) {
        if (x<(-LIMIT>>8) || x>((LIMIT-1)>>8) || z<(-LIMIT>>8) || z>((LIMIT-1)>>8))
            throw new IllegalArgumentException("Map region outside world");
        return "r."+x+"."+z+".tas";
    }

    private static byte[] read(Path file) throws IOException {
        try (var in=Files.newInputStream(file,NOFOLLOW_LINKS)) {
            byte[] bytes=in.readNBytes(FILE_LIMIT+1);

            return bytes;
        } catch (NoSuchFileException missing) {
            if (!Files.notExists(file,NOFOLLOW_LINKS)) throw missing;
            return null;
        }
    }

    private static void replace(Path file,byte[] bytes) throws IOException {
        Path temp=Files.createTempFile(file.getParent(),".survey-", ".tmp");
        try {
            Files.write(temp,bytes,StandardOpenOption.TRUNCATE_EXISTING,NOFOLLOW_LINKS);
            try { Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }

    static byte[] wrap(int magic,int x,int z,byte[] payload) throws IOException {
        if (payload.length>MAX) throw new IOException("Excess map data");
        var result=new ByteArrayOutputStream();
        var crc=new CRC32();
        try (var out=new DataOutputStream(new CheckedOutputStream(result,crc))) {
            out.writeInt(magic);
            out.writeByte(VERSION);
            out.writeInt(x);
            out.writeInt(z);
            out.writeInt(payload.length);
            var zipped=new DeflaterOutputStream(out);
            zipped.write(payload);
            zipped.finish();
            zipped.close();
        }
        new DataOutputStream(result).writeInt((int)crc.getValue());
        if (result.size()>FILE_LIMIT) throw new IOException("Excess compressed map data");
        return result.toByteArray();
    }

    static byte[] unwrap(int magic,int x,int z,byte[] bytes) throws IOException {
        if (bytes.length<22 || bytes.length>FILE_LIMIT) throw new IOException("Bad map length");
        var crc=new CRC32();
        crc.update(bytes,0,bytes.length-4);
        var in=new DataInputStream(new ByteArrayInputStream(bytes));
        if (in.readInt()!=magic || in.readUnsignedByte()!=VERSION || in.readInt()!=x || in.readInt()!=z)
            throw new IOException("Wrong map version or coordinates");
        int length=in.readInt();
        if (length<0 || length>MAX || (magic==PINS && length>32768)) throw new IOException("Bad payload length");
        int packed=in.available()-4;
        in.skipNBytes(packed);
        if (in.readInt()!=(int)crc.getValue()) throw new IOException("Map checksum mismatch");
        var inflater=new Inflater();
        try {
            inflater.setInput(bytes,17,packed);
            byte[] raw=new byte[length];
            if (inflater.inflate(raw)!=length || !inflater.finished() || inflater.getRemaining()!=0)
                throw new IOException("Bad compressed map");
            return raw;
        } catch (DataFormatException e) { throw new IOException("Bad map stream",e); }
        finally { inflater.end(); }
    }

    static byte[] encode(SurveyTile tile) throws IOException {
        var payload=new ByteArrayOutputStream();
        var out=new DataOutputStream(payload);
        byte[] mask=tile.known.toByteArray();
        out.write(mask);
        for (int i=mask.length;i<MASK;i++) out.writeByte(0);
        for (int i=tile.known.nextSetBit(0);i>=0;i=tile.known.nextSetBit(i+1)) {
            out.writeShort(tile.height[i]);
            out.writeByte(tile.ink[i]);
        }
        return wrap(SHEET,tile.x,tile.z,payload.toByteArray());
    }

    static SurveyTile decode(int x,int z,byte[] encoded) throws IOException {
        var in=new DataInputStream(new ByteArrayInputStream(unwrap(SHEET,x,z,encoded)));
        var tile=new SurveyTile(x,z);
        byte[] mask=new byte[MASK];
        in.readFully(mask);
        tile.known.or(java.util.BitSet.valueOf(mask));
        if (in.available()!=tile.known.cardinality()*3) throw new IOException("Bad survey mask");
        for (int i=tile.known.nextSetBit(0);i>=0;i=tile.known.nextSetBit(i+1)) {
            int y=in.readShort(), ink=in.readUnsignedByte();
            if (!inBounds((x<<8)+(i&255),(z<<8)+(i>>8)) || ink<1 || ink>=SurveyInk.RGB.length
                    || (ink==SurveyInk.VOID ? y!=VOID : y< -2032 || y>2031))
                throw new IOException("Bad survey cell");
            tile.height[i]=(short)y;
            tile.ink[i]=(byte)ink;
        }
        return tile;
    }

    @FunctionalInterface interface Decoder<T> { T decode(byte[] bytes) throws IOException; }

    // Only failures parsing bytes already in memory are evidence of malformed data.
    // Sharing violations, ACL failures and failed quarantine moves must reach the retry queue.
    static <T> T validated(Path file,Decoder<T> decoder) throws IOException {
        byte[] bytes=read(file);
        if (bytes==null) return null;
        try { return decoder.decode(bytes); }
        catch (IOException damaged) {
            var backup=file.resolveSibling(file.getFileName()+".damaged-"+java.util.UUID.randomUUID());
            Files.move(file,backup);
            com.mojang.logging.LogUtils.getLogger().warn("Preserved malformed map data as {}",backup.getFileName(),damaged);
            return null;
        }
    }

    SurveyTile load(int x,int z) throws IOException {
        return validated(path(file(x,z)),bytes->decode(x,z,bytes));
    }
    void save(SurveyTile tile) throws IOException { replace(path(file(tile.x,tile.z)),encode(tile)); }
    <T> T pins(Decoder<T> decoder) throws IOException {
        return validated(path("pins.tas"),bytes->decoder.decode(unwrap(PINS,0,0,bytes)));
    }
    void pins(byte[] data) throws IOException { replace(path("pins.tas"),wrap(PINS,0,0,data)); }
}
