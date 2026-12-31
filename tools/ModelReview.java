import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Java 21: java tools/ModelReview.java old.log before.log after.log out.csv
 * Compare three AdultAudit captures of the same roster. "restored" requires a match
 * against the old version AND a difference from the immediately preceding version.
 * These are sampled vertex-position comparisons, not a proof about UVs or topology.
 */
public final class ModelReview {
    private static final List<String> VIEWS=List.of("front","turn","action");
    private static final Pattern FRAME=Pattern.compile(
            "ADULT_MODEL ((?:adult|baby|armored)_[a-z0-9_]+)_(front|turn|action) vertices=([0-9]+)"+
            " hash=([a-f0-9]{1,16}) width=([0-9.eE+-]+) height=([0-9.eE+-]+) pixels=([0-9]+) edge=0"+
            "(?: sorted=([a-f0-9]{1,16}))?");
    private static final Pattern SUMMARY=Pattern.compile(
            "ADULT_SUMMARY models=([0-9]+) babies=([0-9]+) shots=([0-9]+) material_checks=[1-9][0-9]* failed=\\[\\]");
    private static final Pattern VERSION=Pattern.compile("TAS_CHECK_JAR bestiary ([a-zA-Z0-9._+-]+)");

    private record Key(String model,String view) {}
    private record Frame(int vertices,String hash,double width,double height,int pixels,String sorted) {
        Frame {
            if (vertices<=0 || pixels<=300 || !(width>0 && height>0 && Double.isFinite(width+height)))
                throw new IllegalArgumentException("Invalid frame measurements");
        }

        // Each point was rounded to 1e-5 prior to hashing. Width/height use unrounded
        // extrema; allow rounding error on both endpoints when comparing the bounds.
        Match compare(Frame other) {
            if (vertices!=other.vertices || Math.abs(width-other.width)>2e-5 || Math.abs(height-other.height)>2e-5)
                return Match.DIFFERENT;
            if (sorted!=null && other.sorted!=null)
                return sorted.equals(other.sorted)?Match.SAME:Match.DIFFERENT;
            return hash.equals(other.hash)?Match.SAME:Match.UNKNOWN;
        }
        boolean reordered(Frame other) {
            return compare(other)==Match.SAME && !hash.equals(other.hash);
        }
        String csv() {
            return vertices+","+hash+","+Objects.toString(sorted,"")+","+width+","+height+","+pixels;
        }
    }

    private enum Match {
        SAME, DIFFERENT, UNKNOWN;

        // A model matches only when all three views match.
        Match and(Match next) {
            if (this==DIFFERENT || next==DIFFERENT) return DIFFERENT;
            return this==UNKNOWN || next==UNKNOWN?UNKNOWN:SAME;
        }
        String label() { return name().toLowerCase(Locale.ROOT); }
    }

    private static String status(Match old,Match before) {
        if (old==Match.UNKNOWN || before==Match.UNKNOWN) return "review";
        if (old==Match.SAME) return before==Match.SAME?"unchanged":"restored";
        return before==Match.SAME?"retained":"remodeled";
    }

    private record Capture(Map<Key,Frame> frames,Set<String> models,String version) {
        static Capture read(Path file) throws IOException {
            var frames=new LinkedHashMap<Key,Frame>();
            var models=new TreeSet<String>();
            int expected=0,babies=0;
            String version="unknown";
            int lineNo=0;
            try (var reader=Files.newBufferedReader(file)) {
                for (String line;(line=reader.readLine())!=null;) {
                    lineNo++;
                    line=line.strip();
                    if (line.startsWith("ADULT_FAILURE") || line.startsWith("BUILD FAILED"))
                        throw new IllegalArgumentException(line);
                    if (line.startsWith("ADULT_MODEL ")) {
                        var m=FRAME.matcher(line);
                        if (expected!=0 || !m.matches()) throw new IllegalArgumentException("Bad or clipped frame: "+line);
                        var key=new Key(m.group(1),m.group(2));
                        var frame=new Frame(Integer.parseInt(m.group(3)),m.group(4),Double.parseDouble(m.group(5)),
                                Double.parseDouble(m.group(6)),Integer.parseInt(m.group(7)),m.group(8));
                        if (frames.putIfAbsent(key,frame)!=null) throw new IllegalArgumentException("Duplicate "+key);
                        models.add(key.model);
                    } else if (line.startsWith("ADULT_SUMMARY")) {
                        var summary=SUMMARY.matcher(line);
                        if (expected!=0 || !summary.matches()) throw new IllegalArgumentException("Invalid summary: "+line);
                        expected=Integer.parseInt(summary.group(3));
                        babies=Integer.parseInt(summary.group(2));
                        if (expected!=3*Integer.parseInt(summary.group(1)) || expected!=366 && expected!=51)
                            throw new IllegalArgumentException("Unexpected roster: "+line);
                    } else if (line.startsWith("TAS_CHECK_JAR bestiary ")) {
                        var tag=VERSION.matcher(line);
                        if (!tag.matches() || !version.equals("unknown") && !version.equals(tag.group(1)))
                            throw new IllegalArgumentException("Inconsistent version: "+line);
                        version=tag.group(1);
                    }
                }
            } catch (IllegalArgumentException bad) {
                throw new IOException(file+":"+lineNo+" "+bad.getMessage(),bad);
            }
            if (expected==0) throw new IOException(file+": missing completed ADULT_SUMMARY");
            for (String model:models) {
                if (model.startsWith("armored_")!=(expected==51))
                    throw new IOException(file+": unexpected model group "+model);
                for (String view:VIEWS) if (!frames.containsKey(new Key(model,view)))
                    throw new IOException(file+": missing "+model+"_"+view);
            }
            if (frames.size()!=expected || babies!=(expected==366?15:0)
                    || models.stream().filter(id->id.startsWith("baby_")).count()!=babies)
                throw new IOException(file+": incomplete roster: "+frames.size()+"/"+expected+" frames");
            return new Capture(frames,models,version);
        }

        void checkRoster(Capture other,Path file) throws IOException {
            if (!models.equals(other.models)) {
                var missing=new TreeSet<>(models);
                missing.removeAll(other.models);
                var extra=new TreeSet<>(other.models);
                extra.removeAll(models);
                throw new IOException(file+": mismatched roster; missing="+missing+" extra="+extra);
            }
        }
    }

    private static String header(String name) {
        return name+"_"+String.join(","+name+"_","version","vertices","hash","sorted","width","height","pixels");
    }
    private static String delta(Frame sample,Frame base) {
        return (sample.vertices-base.vertices)+","+String.format(Locale.ROOT,"%.8f,%.8f,",
                sample.width-base.width,sample.height-base.height)+(sample.pixels-base.pixels);
    }
    public static void main(String[] args) throws IOException {
        if (args.length!=4) throw new IllegalArgumentException("old.log before.log after.log out.csv");
        var old=Capture.read(Path.of(args[0]));
        var before=Capture.read(Path.of(args[1]));
        var after=Capture.read(Path.of(args[2]));
        old.checkRoster(before,Path.of(args[1]));
        old.checkRoster(after,Path.of(args[2]));
        var lines=new ArrayList<String>();
        lines.add("model,view,model_result,frame_result,vs_old,vs_before,reordered_vs_old,reordered_vs_before,"+
                header("old")+","+header("before")+","+header("after")+
                ",vertices_delta_old,width_delta_old,height_delta_old,pixels_delta_old"+
                ",vertices_delta_before,width_delta_before,height_delta_before,pixels_delta_before");
        var models=new TreeMap<String,Integer>();
        var frames=new TreeMap<String,Integer>();
        int reorderOld=0,reorderBefore=0;
        for (String model:old.models) {
            Match allOld=Match.SAME,allBefore=Match.SAME;
            for (String view:VIEWS) {
                var key=new Key(model,view);
                var latest=after.frames.get(key);
                allOld=allOld.and(latest.compare(old.frames.get(key)));
                allBefore=allBefore.and(latest.compare(before.frames.get(key)));
            }
            String result=status(allOld,allBefore);
            models.merge(result,1,Integer::sum);
            for (String view:VIEWS) {
                var key=new Key(model,view);
                var a=old.frames.get(key);
                var b=before.frames.get(key);
                var c=after.frames.get(key);
                var toOld=c.compare(a);
                var toBefore=c.compare(b);
                String frame=status(toOld,toBefore);
                frames.merge(frame,1,Integer::sum);
                if (c.reordered(a)) reorderOld++;
                if (c.reordered(b)) reorderBefore++;
                lines.add(model+","+view+","+result+","+frame+","+toOld.label()+","+toBefore.label()+","+
                        c.reordered(a)+","+c.reordered(b)+","+old.version+","+a.csv()+","+before.version+","+
                        b.csv()+","+after.version+","+c.csv()+","+delta(c,a)+","+delta(c,b));
            }
        }
        Path out=Path.of(args[3]).toAbsolutePath().normalize();
        for (int i=0;i<3;i++) if (Files.exists(out) && Files.isSameFile(out,Path.of(args[i])))
            throw new IOException("Refusing to overwrite an input log: "+out);
        Files.createDirectories(out.getParent());
        Files.write(out,lines);
        System.out.printf("versions=%s/%s/%s models=%s frames=%s reorderedVsOld=%d reorderedVsBefore=%d%n",
                old.version,before.version,after.version,models,frames,reorderOld,reorderBefore);
    }
}
