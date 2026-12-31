import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

/**
 * Java 21, no game or external libraries. Run from the project root:
 * java tools/TextureNoiseAudit.java old.jar new.jar output [old-source.zip] [art/mobs] [crops.txt]
 * The optional crop table is "species/tile width height" (one observation per line).
 * Review scores are visual triage, never release thresholds. Use --self-test for synthetic controls.
 */
public final class TextureNoiseAudit {
    static final String ROOT="assets/the_ancient_souls/", ART="textures/block/fauna/";
    static final int STEP=12, SPIKE=30;
    record Size(int w,int h) {
        Size {
            if (w<1 || h<1) throw new IllegalArgumentException("Invalid size "+w+"x"+h);
        }
        boolean small() { return Math.min(w,h)<2 || w*h<12; }
        boolean repeats(Size drawing) { return w>drawing.w || h>drawing.h; }
        public String toString() { return w+"x"+h; }
    }
    record Crop(String file,Size size) {}
    record Picture(Size size,int[] pixels) {
        static Picture read(InputStream in) throws IOException {
            BufferedImage im=ImageIO.read(in);
            if (im==null) throw new IOException("Unreadable PNG");
            int w=im.getWidth(),h=im.getHeight();
            return new Picture(new Size(w,h),im.getRGB(0,0,w,h,null,0,w));
        }
        Picture center(Size crop) {
            if (crop.equals(size)) return this;
            if (crop.repeats(size)) throw new IllegalArgumentException("Crop "+crop+" larger than "+size);
            int[] result=new int[crop.w*crop.h];
            int start=(size.h-crop.h)/2*size.w+(size.w-crop.w)/2;
            for (int y=0;y<crop.h;y++)
                System.arraycopy(pixels,start+y*size.w,result,y*crop.w,crop.w);
            return new Picture(crop,result);
        }
    }

    static Map<String,Picture> load(Path jar) throws IOException {
        var files=new TreeMap<String,Picture>();
        try (var zip=new ZipFile(jar.toFile())) {
            for (var e:Collections.list(zip.entries())) {
                String name=e.getName();
                if (!name.startsWith(ROOT) || !name.toLowerCase(Locale.ROOT).endsWith(".png")) continue;
                try (var in=zip.getInputStream(e)) {
                    if (files.put(name.substring(ROOT.length()),Picture.read(in))!=null)
                        throw new IOException("Duplicate PNG: "+name);
                } catch (IOException failure) { throw new IOException(jar+" "+name,failure); }
            }
        }
        if (files.isEmpty()) throw new IOException("No "+ROOT+" PNGs in "+jar);
        return files;
    }

    // A periodic-looking painting may be intentional. Never infer the unpadded dimensions by
    // autocorrelation: derive them independently for each version from its actual .pixels sources.
    static Map<String,Size> sources(Path path) throws IOException {
        var sizes=new TreeMap<String,Size>();
        if (Files.isDirectory(path)) {
            Path dir=Files.isDirectory(path.resolve("art/mobs"))?path.resolve("art/mobs"):path;
            try (var files=Files.newDirectoryStream(dir,"*.pixels")) {
                for (var file:files) parse(sizes,file.getFileName().toString(),Files.readAllLines(file));
            }
        } else try (var zip=new ZipFile(path.toFile())) {
            for (var e:Collections.list(zip.entries())) {
                String name=e.getName();
                if (!name.matches("(.*/)?art/mobs/[a-z0-9_]+\\.pixels")) continue;
                try (var in=new BufferedReader(new InputStreamReader(zip.getInputStream(e),StandardCharsets.UTF_8))) {
                    parse(sizes,name.substring(name.lastIndexOf('/')+1),in.lines().toList());
                }
            }
        }
        if (sizes.isEmpty()) throw new IOException("No .pixels in "+path);
        return sizes;
    }
    static void parse(Map<String,Size> sizes,String file,List<String> lines) throws IOException {
        String tile=null;
        int w=0,h=0;
        for (int i=0;i<=lines.size();i++) {
            String s=i==lines.size()?"[]":lines.get(i).strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            if (s.startsWith("[")) {
                if (tile!=null && (w>16 || h>16 || h==0 || sizes.put(tile,new Size(w,h))!=null))
                    throw new IOException("Duplicate or invalid drawing: "+tile);
                tile=ART+file.substring(0,file.length()-7)+"/"+s.substring(1,s.length()-1)+".png";
                h=w=0;
            } else if (tile!=null) {
                if (w!=0 && w!=s.length()) throw new IOException("Ragged drawing: "+tile);
                w=s.length();
                h++;
            }
        }
    }

    static Map<Crop,Integer> crops(Path path) throws IOException {
        var result=new LinkedHashMap<Crop,Integer>();
        for (String line:Files.readAllLines(path)) {
            if (line.isBlank() || line.strip().startsWith("#")) continue;
            var parts=line.strip().split("\\s+");
            if (parts.length!=3 || !parts[0].matches("[a-z0-9_]+/[a-z0-9_]+"))
                throw new IOException("Invalid crop: "+line);
            var size=new Size(Integer.parseInt(parts[1]),Integer.parseInt(parts[2]));
            if (size.w>16 || size.h>16) throw new IOException("Out of atlas: "+line);
            result.merge(new Crop(ART+parts[0]+".png",size),1,Integer::sum);
        }
        if (result.isEmpty()) throw new IOException("Empty crop table "+path);
        return result;
    }

    static int luma(int c) {
        return (54*(c>>16&255)+183*(c>>8&255)+19*(c&255)+128)>>8;
    }
    static int distance(int a,int b) {
        return Math.max(Math.abs((a&255)-(b&255)),Math.max(
                Math.abs((a>>8&255)-(b>>8&255)),Math.abs((a>>16&255)-(b>>16&255))));
    }
    static double ratio(long n,long d) { return d==0?0:(double)n/d; }
    static String decimal(double n) { return String.format(Locale.ROOT,"%.5f",n); }

    // Rates use eligible windows, not canvas area. Keep raw denominators so thin silhouettes,
    // tiny eyes and linework never look "clean" merely for having no measurable neighbourhoods.
    static final class Stats {
        long visible,core,dots,specks,quads,saddles,lines,zigzags,edges,steps,residual;
        void add(Stats s) {
            visible+=s.visible; core+=s.core; dots+=s.dots; specks+=s.specks;
            quads+=s.quads; saddles+=s.saddles; lines+=s.lines; zigzags+=s.zigzags;
            edges+=s.edges; steps+=s.steps; residual+=s.residual;
        }
        double highpass() { return ratio(residual,4*core); }
        // Shrink sparse estimates toward zero. Mean high-pass and contrast steps are descriptive.
        double priority() {
            return 100*(ratio(dots,core+16)+.5*ratio(specks,core+16)
                    +ratio(saddles,quads+24)+ratio(zigzags,lines+24));
        }
        String reasons() {
            var why=new ArrayList<String>();
            if (dots>=3 && ratio(dots,core)>=.025) why.add("impulses");
            if (specks>=5 && ratio(specks,core)>=.08) why.add("micro");
            if (saddles>=4 && ratio(saddles,quads)>=.04) why.add("checker");
            if (zigzags>=5 && ratio(zigzags,lines)>=.05) why.add("zigzag");
            return String.join("+",why);
        }
        static String header(String prefix) {
            return prefix+String.join(","+prefix,"visible","core","dots","dot_rate","micro_px","micro_rate",
                    "quads","checker","checker_rate","runs","zigzag","zigzag_rate","edges","step_rate","highpass");
        }
        String values() {
            return visible+","+core+","+dots+","+decimal(ratio(dots,core))+","+specks+","+decimal(ratio(specks,core))+
                    ","+quads+","+saddles+","+decimal(ratio(saddles,quads))+","+lines+","+zigzags+
                    ","+decimal(ratio(zigzags,lines))+","+edges+","+decimal(ratio(steps,edges))+","+decimal(highpass());
        }
    }

    static Stats measure(Picture image) {
        int w=image.size.w,h=image.size.h;
        int[] p=image.pixels,lum=new int[p.length];
        boolean[] ink=new boolean[p.length],inside=new boolean[p.length];
        var s=new Stats();
        for (int i=0;i<p.length;i++) {
            ink[i]=(p[i]>>>24)>=128;
            if (ink[i]) s.visible++;
            lum[i]=luma(p[i]);
        }
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            int i=x+y*w;
            if (!ink[i]) continue;
            for (int axis=0;axis<2;axis++) {
                int d=axis==0?1:w,left=axis==0?w-x:h-y;
                if (left<2 || !ink[i+d]) continue;
                int a=lum[i]-lum[i+d];
                s.edges++;
                if (Math.abs(a)>=STEP) s.steps++;
                if (left<4 || !ink[i+2*d] || !ink[i+3*d]) continue;
                int b=lum[i+d]-lum[i+2*d],c=lum[i+2*d]-lum[i+3*d];
                s.lines++;
                if (a*b<0 && b*c<0 && Math.min(Math.abs(a),Math.min(Math.abs(b),Math.abs(c)))>=STEP)
                    s.zigzags++;
            }
            if (x+1<w && y+1<h && ink[i+1] && ink[i+w] && ink[i+w+1]) {
                s.quads++;
                int a=lum[i],b=lum[i+1],c=lum[i+w],d=lum[i+w+1];
                if (Math.max(Math.min(a,d)-Math.max(b,c),Math.min(b,c)-Math.max(a,d))>=STEP)
                    s.saddles++;
            }
            if (x==0 || x==w-1 || y==0 || y==h-1) continue;
            int light=0,dark=0,valid=0;
            for (int dy=-1;dy<=1;dy++) for (int dx=-1;dx<=1;dx++) {
                int j=i+dy*w+dx;
                if (j==i || !ink[j]) continue;
                valid++;
                if (lum[i]-lum[j]>=SPIKE) light++;
                if (lum[j]-lum[i]>=SPIKE) dark++;
            }
            if (valid!=8) continue;
            inside[i]=true;
            s.core++;
            if (Math.max(light,dark)>=7) s.dots++;
            s.residual+=Math.abs(4*lum[i]-lum[i-1]-lum[i+1]-lum[i-w]-lum[i+w]);
        }
        // Eight-connected near-colour components keep diagonal strokes together. Reject any
        // component touching transparent pixels, the perimeter, or larger than two texels.
        boolean[] seen=new boolean[p.length];
        int[] q=new int[p.length];
        for (int i=0;i<p.length;i++) {
            if (seen[i] || !inside[i]) continue;
            q[0]=i;
            seen[i]=true;
            int n=1;
            boolean border=false;
            for (int k=0;k<n;k++) {
                int at=q[k];
                if (!inside[at]) { border=true; continue; }
                for (int dy=-1;dy<=1;dy++) for (int dx=-1;dx<=1;dx++) {
                    int j=at+dy*w+dx;
                    if (distance(p[at],p[j])<STEP) {
                        if (!inside[j]) border=true;
                        if (!seen[j]) { seen[j]=true; q[n++]=j; }
                    }
                }
            }
            if (!border && n<=2) {
                for (int k=0;k<n;k++) {
                    int at=q[k];
                    if (Math.abs(4*lum[at]-lum[at-1]-lum[at+1]-lum[at-w]-lum[at+w])>=4*STEP)
                        s.specks++;
                }
            }
        }
        return s;
    }

    record Row(String view,String group,String file,Size before,Size after,int observations,
               boolean repeatOld,boolean repeatNew,int changed,Stats old,Stats now) {
        String reasons() {
            if (view.equals("atlas") || after.small()) return "";
            if (!file.startsWith(ART) && now.core<6) return "";
            return now.reasons();
        }
        String csv() {
            return view+","+group+","+quote(file)+","+before.w+","+before.h+","+after.w+","+after.h+","+
                    observations+","+repeatOld+","+repeatNew+","+changed+","+reasons()+","+
                    decimal(old.priority())+","+decimal(now.priority())+","+decimal(now.priority()-old.priority())+
                    ","+old.values()+","+now.values();
        }
    }

    static final class Group {
        final Stats old=new Stats(),now=new Stats();
        int rows,changed,reviews,repeated;
        void add(Row r) {
            old.add(r.old); now.add(r.now);
            rows++;
            if (r.changed!=0) changed++;
            if (!r.reasons().isEmpty()) reviews++;
            if (r.repeatNew) repeated++;
        }
        String csv() {
            return rows+","+changed+","+reviews+","+repeated+","+old.values()+","+now.values();
        }
    }

    static String quote(String s) { return "\""+s.replace("\"","\"\"")+"\""; }
    final Map<String,Group> groups=new TreeMap<>();
    final List<Row> rows=new ArrayList<>();
    final List<String> issues=new ArrayList<>();

    void issue(String file,String kind,String detail) {
        issues.add(quote(file)+","+kind+","+quote(detail));
    }
    void collect(String view,String file,Picture a,Picture b,Size artA,Size artB,int n) {
        String group=file.startsWith(ART)?"mob_"+(artB.small()?"small":"broad"):
                file.substring(0,Math.max(0,file.lastIndexOf('/'))).replace("textures/","");
        if (view.equals("crop")) group="mob_"+(b.size.small()?"small":"broad")+(b.size.repeats(artB)?"_repeat":"_fit");
        int changes=0;
        if (a.size.equals(b.size)) {
            for (int i=0;i<a.pixels.length;i++) {
                int x=a.pixels[i],y=b.pixels[i];
                if (x!=y && (x>>>24)!=0 && (y>>>24)!=0) changes++;
            }
        } else changes=-1;
        var row=new Row(view,group,file,a.size,b.size,n,a.size.repeats(artA),b.size.repeats(artB),
                changes,measure(a),measure(b));
        rows.add(row);
        addGroup(view,"ALL",row);
        addGroup(view,group,row);
        if (file.startsWith(ART)) {
            addGroup(view,"mob",row);
            addGroup(view,"species/"+file.substring(ART.length(),file.lastIndexOf('/')),row);
        } else {
            String family=group.split("/")[0];
            addGroup(view,family+"/ALL",row);
        }
    }
    void addGroup(String view,String group,Row row) {
        groups.computeIfAbsent(view+","+group,k->new Group()).add(row);
    }

    void compare(Map<String,Picture> old,Map<String,Picture> now,Map<String,Size> oldArt,
                 Map<String,Size> newArt,Map<Crop,Integer> usage) {
        var paths=new TreeSet<>(old.keySet());
        paths.addAll(now.keySet());
        for (String file:paths) {
            var a=old.get(file);
            var b=now.get(file);
            if (a==null || b==null) {
                issue(file,a==null?"added":"missing",(a==null?b:a).size.toString());
                continue;
            }
            if (!a.size.equals(b.size)) {
                issue(file,"dimensions",a.size+" -> "+b.size);
                continue;
            }
            int alpha=0,mask=0;
            for (int i=0;i<a.pixels.length;i++) {
                int x=a.pixels[i]>>>24,y=b.pixels[i]>>>24;
                if (x!=y) alpha++;
                if ((x==0)!=(y==0)) mask++;
            }
            if (alpha>0) issue(file,"alpha",alpha+" values changed; "+mask+" crossed transparent");
            if (!file.startsWith(ART)) {
                collect("effective",file,a,b,a.size,b.size,1);
                continue;
            }
            var da=oldArt.get(file);
            var db=newArt.get(file);
            if (da==null || db==null || !a.size.equals(new Size(16,16))) {
                issue(file,"atlas_source","atlas="+a.size+" source="+da+" -> "+db);
                continue;
            }
            collect("effective",file,a.center(da),b.center(db),da,db,1);
            collect("atlas",file,a,b,da,db,1);
        }
        for (var file:oldArt.keySet()) if (!old.containsKey(file)) issue(file,"old_source_only","");
        for (var file:newArt.keySet()) if (!now.containsKey(file)) issue(file,"new_source_only","");
        for (var item:usage.entrySet()) {
            String file=item.getKey().file;
            Size size=item.getKey().size;
            var a=old.get(file);
            var b=now.get(file);
            if (a==null || b==null || size.repeats(a.size) || size.repeats(b.size)
                    || !oldArt.containsKey(file) || !newArt.containsKey(file)) {
                issue(file,"unmatched_crop",size.toString());
                continue;
            }
            collect("crop",file,a.center(size),b.center(size),oldArt.get(file),newArt.get(file),item.getValue());
        }
    }

    void report(Path out) throws IOException {
        Files.createDirectories(out);
        rows.sort(Comparator.<Row>comparingDouble(r->r.now.priority()).reversed()
                .thenComparing(Row::file).thenComparing(r->r.after.toString()));
        String metrics=Stats.header("old_")+","+Stats.header("new_");
        String columns="view,group,png,old_w,old_h,new_w,new_h,observations,old_repeated,new_repeated,"+
                "visible_changed,review,old_priority,new_priority,priority_delta,"+metrics;
        List<String> effective=new ArrayList<>(),atlas=new ArrayList<>(),crops=new ArrayList<>(),review=new ArrayList<>();
        for (var list:List.of(effective,atlas,crops,review)) list.add(columns);
        for (Row r:rows) {
            String line=r.csv();
            switch (r.view) {
                case "effective" -> effective.add(line);
                case "atlas" -> atlas.add(line);
                case "crop" -> crops.add(line);
            }
            if (!r.reasons().isEmpty()) review.add(line);
        }
        Files.write(out.resolve("textures.csv"),effective);
        Files.write(out.resolve("atlas.csv"),atlas);
        Files.write(out.resolve("crops.csv"),crops);
        Files.write(out.resolve("review.csv"),review);
        var totals=new ArrayList<String>();
        totals.add("view,group,rows,changed,review,repeated,"+metrics);
        groups.forEach((key,value)->totals.add(key+","+value.csv()));
        Files.write(out.resolve("groups.csv"),totals);
        var integrity=new ArrayList<String>();
        integrity.add("png,issue,detail");
        integrity.addAll(issues);
        Files.write(out.resolve("integrity.csv"),integrity);
        Files.writeString(out.resolve("metrics.txt"),"""
                textures.csv: One comparable PNG per row. Fauna uses each release's own centered source footprint.
                atlas.csv: Full 16x16 fauna sprites including the padding of each release; excluded from review.
                crops.csv: Centered submitted UV sizes. Each (tile,w,h) counts once, observations lists multiplicity.
                Repeated flags a crop extending into padding on at least one axis. Only the baseline uses cyclic padding.
                Small means width or height <2 or area <12. Groups use NEW dimensions. Species and family totals overlap.
                Groups sum numerators and denominators before division. Rate 0 with denominator 0 means not measured.
                Visible: alpha >=128. Integrity compares all alpha bytes, including translucent values.
                Visible_changed counts differing pixels with nonzero alpha on both sides; -1 means source size changed.
                Luma Y = round((54R+183G+19B)/256). Only fully visible windows count.
                Core: all 9 positions of a 3x3 neighbourhood visible. Denominator for dots, micro_px and highpass.
                Dots: center brighter/darker than at least seven neighbours by >=30 Y, all in the same direction.
                Micro_px: pixels of 1-2px 8-connected patches (RGB channel distances <12) away from the border
                and transparency, deviating by >=12 Y from the mean of four cardinal neighbours.
                Checker: 2x2 quads with both diagonally opposite points >=12 Y above the other two.
                Zigzag: 4px horizontal/vertical runs with three >=12 Y changes alternating in sign.
                Step_rate: fraction of horizontal/vertical adjacent pairs differing by >=12 Y.
                Highpass: mean absolute difference between center Y and four-neighbour mean, in Y units.
                Priority = 100*((dots + micro_px/2)/(core+16) + checker/(quads+24) + zigzag/(runs+24)).
                Priority is not a percentage. Review flags require both support and density, excluding small areas
                and non-fauna silhouettes with fewer than six core pixels. A repeated motif can be intentional.
                Review rows from different views can refer to the same file. Filter by view before counting.
                Missing, added, resized, unmatched and alpha-modified assets are reported in integrity.csv.
                """);
        System.out.printf("effective=%d atlas=%d crops=%d review_rows=%d integrity_issues=%d%n",
                effective.size()-1,atlas.size()-1,crops.size()-1,review.size()-1,issues.size());
        for (String view:List.of("effective","atlas","crop")) {
            if (groups.containsKey(view+",ALL")) System.out.println(view+" "+groups.get(view+",ALL").csv());
        }
    }

    static void check(boolean ok,String what) {
        if (!ok) throw new AssertionError(what);
    }
    static void selfTest() {
        int[] p=new int[256];
        var image=new Picture(new Size(16,16),p);
        for (int i=0;i<p.length;i++) p[i]=((i%16+i/16)%2==0?0xff404040:0xffaaaaaa);
        var checker=measure(image);
        check(checker.saddles==225 && checker.zigzags==416 && checker.dots==0,"checker");
        for (int i=0;i<p.length;i++) p[i]&=0xffffff;
        check(measure(image).visible==0 && measure(image).priority()==0,"transparent");
        for (int i=0;i<p.length;i++) p[i]=0xff000000+(i%16)*0x101010;
        check(measure(image).priority()==0,"smooth ramp");
        Arrays.fill(p,0xff535353);
        p[34]=p[38]=0xffffffff;
        check(measure(image).dots==2 && measure(image).reasons().isEmpty(),"eye pair");
        p[122]=p[131]=p[135]=p[187]=0xffffffff;
        var impulses=measure(image);
        check(impulses.dots==6 && impulses.specks==6 && !impulses.reasons().isEmpty(),"scattered impulses");
        Arrays.fill(p,0);
        for (int i=0;i<16;i++) p[i*17]=0xffcccccc;
        check(measure(image).core==0 && measure(image).reasons().isEmpty(),"diagonal outline");
        for (int i=0;i<p.length;i++) p[i]=i;
        check(Arrays.equals(image.center(new Size(3,2)).pixels,new int[]{118,119,120,134,135,136}),"center crop");
        var strip=new Picture(new Size(1,4),new int[]{-1,0xff000000,-1,0xff000000});
        check(measure(strip).zigzags==1 && strip.size.small(),"narrow repeat");
        var changed=new Picture(new Size(1,4),new int[]{0x00ffffff,0xff000000,-1,0xff000000});
        var probe=new TextureNoiseAudit();
        probe.compare(Map.of("item/a.png",strip,"item/b.png",strip,"item/c.png",strip),
                Map.of("item/a.png",changed,"item/b.png",image,"item/d.png",strip),Map.of(),Map.of(),Map.of());
        check(probe.issues.size()==4 && List.of("alpha","dimensions","missing","added").stream()
                .allMatch(kind->probe.issues.stream().anyMatch(row->row.contains(","+kind+","))),"integrity");
        System.out.println("Synthetic texture controls passed");
    }

    public static void main(String[] args) throws IOException {
        if (args.length==1 && args[0].equals("--self-test")) { selfTest(); return; }
        if (args.length<3 || args.length>7) throw new IllegalArgumentException(
                "old.jar new.jar reportDir [old-source.zip] [art/mobs] [crops.txt] [expected-new-tiles.txt]");
        ImageIO.setUseCache(false);
        var audit=new TextureNoiseAudit();
        var old=load(Path.of(args[0]));
        var now=load(Path.of(args[1]));
        var oldArt=sources(Path.of(args.length>3?args[3]:args[0].replaceFirst("(?i)\\.jar$","-source.zip")));
        var newArt=sources(Path.of(args.length>4?args[4]:"art/mobs"));
        var usage=args.length>5?crops(Path.of(args[5])):Map.<Crop,Integer>of();
        System.out.println("old="+old.size()+" new="+now.size()+" old_art="+oldArt.size()+" new_art="+newArt.size());
        // Explicit additions have no baseline. Validate them separately from comparable pairs.
        if (args.length==7) {
            var expected=Files.readAllLines(Path.of(args[6]));
            var original=new TreeMap<>(now);
            for (String tile:expected) {
                String file=ART+tile+".png";
                var added=original.remove(file);
                if (old.containsKey(file) || added==null || !newArt.containsKey(file)
                        || !added.size.equals(new Size(16,16))
                        || Arrays.stream(added.pixels).anyMatch(c->(c>>>24)!=255))
                    throw new IOException("Invalid declared addition "+file);
            }
            var comparable=new TreeMap<>(newArt);
            for (String tile:expected) comparable.remove(ART+tile+".png");
            audit.compare(old,original,oldArt,comparable,usage);
            System.out.println("Validated new opaque 16x16 tiles="+expected.size());
        } else audit.compare(old,now,oldArt,newArt,usage);
        audit.report(Path.of(args[2]));
        if (!audit.issues.isEmpty()) throw new IOException("Review "+audit.issues.size()+" integrity issue(s) in integrity.csv");
    }
}
