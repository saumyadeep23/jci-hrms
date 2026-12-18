package in.gov.jci.hrms.ipr;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Service;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Server-generated document: immutable revision data and HR snapshot only. */
@Service
public class IprPdfService {
    static final String[] MOVABLE_NUMBERS={"(i)","(ii)","(iii)","(iv)","(v)","(vi)","(vii)","(viii)","(ix)"};
    static final String[] MOVABLE_LABELS={"Cash in hand","Deposits in banks, financial institutions, NBFCs and co-operative societies",
        "Bonds, debentures, shares, mutual funds and other investments","NSS, postal savings, insurance policies and financial instruments",
        "Provident Fund / New Pension Scheme","Personal loans / advances given and other receivables","Motor vehicles / aircraft / yachts / ships",
        "Jewellery and bullion (gold, silver, precious stones / metals)","Any other movable assets"};
    static final List<List<String>> MOVABLE_KEYS=List.of(List.of("CASH"),List.of("BANK_DEPOSIT"),List.of("BONDS_SHARES_FUNDS"),List.of("POSTAL_INSURANCE"),List.of("PF_NPS"),List.of("PERSONAL_ADVANCE"),List.of("VEHICLE"),List.of("JEWELLERY","BULLION"),List.of("OTHER"));
    public static final String DECLARATION="I hereby declare that the return enclosed namely, Forms I to IV are complete, true and correct to the best of my knowledge and belief, in respect of information due to be furnished by me under the provisions of section 44 of the Lokpal and Lokayuktas Act, 2013.";
    public byte[] generate(Map<String,Object> submitted) {
        try(var doc=new PDDocument();var bytes=new ByteArrayOutputStream()) {
            Writer w=new Writer(doc);
            w.line("THE JUTE CORPORATION OF INDIA LIMITED",true);
            w.line("APPENDIX I - [Rule 3(1)]",true);
            w.line("RETURN OF ASSETS AND LIABILITIES",true);
            w.line("As on 31 December "+submitted.get("reportingYear"),true);
            w.line("Reference: "+submitted.get("reference")+" | Version: "+submitted.get("revision"),false);
            w.line("Submitted: "+date(submitted.get("submittedAt")),false);
            w.line("Original receipt: "+date(submitted.get("firstSubmittedAt")),false);
            Map<?,?> profile=(Map<?,?>)submitted.get("profile");
            w.line("Organisation: The Jute Corporation of India Limited",false);
            w.line("Head Office: Patsan Bhavan, 3rd & 4th Floor, Action Area I, New Town, West Bengal - 700156",false);
            w.line("Service: Central Public Sector Enterprises (CPSE)",false);
            w.line("PERSONAL DETAILS (HR records at submission)",true);
            for(String key:List.of("employeeCode","name","designation","department","posting","dateOfBirth","dateOfJoining","maritalStatus","spouseName","spouseDob"))
                w.line(label(key)+": "+value(profile.get(key)),false);
            w.line("DEPENDENTS (HR records at submission)",true);
            for(Object dependent:(List<?>)profile.get("dependents")) {
                Map<?,?> d=(Map<?,?>)dependent;
                w.line(value(d.get("name"))+" | "+value(d.get("relationship"))+" | DOB: "+value(d.get("dateOfBirth")),false);
            }
            Map<?,?> form=(Map<?,?>)submitted.get("form");
            w.line("DECLARATION",true);w.line(DECLARATION,false);
            w.line("The return includes the assets and liabilities of self, spouse and dependent children. Indicate the employee's interest in Hindu Undivided Family property and explain any approximate valuation. Dependent children means sons and daughters wholly dependent on the employee for their livelihood, as described in the supplied template.",false);
            signature(w,submitted,profile);
            w.section("APPENDIX II - FORM No. I",PDRectangle.A4);
            w.line("Details of public servant, spouse and dependent children",true);
            var people=new ArrayList<List<String>>();
            people.add(List.of("1","Self",value(profile.get("name")),value(profile.get("designation")),"This return"));
            people.add(List.of("2","Spouse",value(profile.get("spouseName")),value(profile.get("spousePublicPosition")),value(profile.get("spouseSeparateReturn"))));
            int person=2;
            for(Object item:list(profile,"dependents")) {var d=(Map<?,?>)item;people.add(List.of(""+(++person),"Dependent child",value(d.get("name")),value(d.get("publicPosition")),value(d.get("separateReturn"))));}
            w.table(List.of("Sl. No.","Relationship","Name","Public position held, if any","Whether return filed separately"),new float[]{30,65,130,130,130},people);
            w.line("Not recorded means information is unavailable in HR records; it does not mean No or Not applicable.",false);signature(w,submitted,profile);
            w.section("FORM No. II",PDRectangle.A4);
            w.line("Statement of movable assets of self, spouse and dependent children",true);
            w.line("As on 31 December "+submitted.get("reportingYear"),false);
            if(Boolean.TRUE.equals(form.get("nilMovables")))w.line("NIL - No reportable movable assets declared.",false);
            movableTable(w,form,profile);
            if(!list(form,"movableAssets").isEmpty())w.line("Supporting particulars of declared movable assets",true);
            int assetNo=0;
            for(Object item:list(form,"movableAssets")) {
                var a=(Map<?,?>)item;w.line("Asset "+(++assetNo)+": "+value(a.get("description")),true);
                var assetRows=new ArrayList<List<String>>();
                assetRows.add(List.of("Category",label(value(a.get("category")).toLowerCase(Locale.ROOT).replace('_',' '))));assetRows.add(List.of("Owner",owner(profile,value(a.get("ownerKey")))));
                for(String k:List.of("amount","ownershipShare","institution","branch","investmentDate","scheme","registrationNumber","purchaseYear","weight","remarks"))
                    if(a.get(k)!=null&&!a.get(k).toString().isBlank())assetRows.add(List.of(label(k)+(k.equals("amount")?" (INR)":""),k.equals("investmentDate")?localDate(a.get(k)):value(a.get(k))));
                w.table(List.of("Movable asset particulars","Declaration"),new float[]{160,330},assetRows);
            }
            w.line("Form II categories",true);
            w.line("(i) Cash; (ii) Bank / financial institution / co-operative deposits; (iii) Bonds, debentures, shares and mutual funds; (iv) NSS, postal savings and insurance; (v) PF / NPS; (vi) Personal loans / advances given and receivables; (vii) Motor vehicles / aircraft / yachts / ships; (viii) Jewellery and bullion; (ix) Other movable assets.",false);
            w.line("Indicate joint ownership share. Record each investment separately with amount, date, scheme, institution and branch. Listed securities use current market value; unlisted firms use book value. Jewellery and bullion require weight details.",false);
            w.line("Personal advances and other movable assets follow the template's reporting thresholds: two months' basic pay where applicable, or INR 1 lakh in other cases.",false);signature(w,submitted,profile);
            w.section("FORM No. III",new PDRectangle(PDRectangle.A4.getHeight(),PDRectangle.A4.getWidth()));
            w.line("Statement of immovable property as on 31 December "+submitted.get("reportingYear"),true);
            if(Boolean.TRUE.equals(form.get("nilReturn"))) w.line("NIL — No immovable property declared.",false);
            var properties=new ArrayList<List<String>>();int propertyNo=0;
            for(Object item:list(form,"properties")) {
                var p=(Map<?,?>)item;
                properties.add(List.of(""+(++propertyNo),value(p.get("type"))+": "+value(p.get("description")),
                    value(p.get("address"))+", "+value(p.get("district"))+", "+value(p.get("state")),value(p.get("area")),value(p.get("natureOfLand")),
                    value(p.get("extentOfInterest"))+"; "+value(p.get("ownershipShare"))+"%",owner(profile,value(p.get("ownerKey"))),
                    localDate(p.get("acquiredOn")),value(p.get("acquisitionMode"))+"; From: "+value(p.get("acquiredFrom"))+"; Cost (INR): "+value(p.get("acquisitionCost"))+"; Funds: "+value(p.get("sourceOfFunds")),
                    value(p.get("presentValue"))+"; "+value(p.get("valuationNote")),value(p.get("annualIncome")),value(p.get("remarks"))+"; Permission / intimation: "+value(p.get("permissionReference"))));
            }
            w.table(List.of("Sl. No.","Description of property","Precise location / distinctive number","Area of land / building","Nature of land","Extent of interest","Name held / relationship","Date acquired","How acquired / person, address, relationship / cost","Present value (INR)","Total annual income (INR)","Remarks"),
                new float[]{25,62,82,48,45,55,70,55,120,60,60,70},properties);
            w.line("Note: Lease includes leases from year to year, exceeding one year, or reserving yearly rent. Where the lessor has official dealings with the employee, disclose the lease irrespective of its term or rent periodicity.",false);signature(w,submitted,profile);
            w.section("FORM No. IV",PDRectangle.A4);
            w.line("Statement of debts and other liabilities as on 31 December "+submitted.get("reportingYear"),true);
            if(Boolean.TRUE.equals(form.get("nilLiabilities")))w.line("NIL - No reportable debts or liabilities declared.",false);
            var liabilities=new ArrayList<List<String>>();int liabilityNo=0;
            for(Object item:list(form,"liabilities")) {var l=(Map<?,?>)item;liabilities.add(List.of(""+(++liabilityNo),owner(profile,value(l.get("debtorKey"))),value(l.get("amount")),value(l.get("creditorAddress")),localDate(l.get("incurredOn")),value(l.get("transactionDetails")),value(l.get("remarks"))));}
            w.table(List.of("Sl. No.","Debtor - self / spouse / dependent child","Amount (INR)","Creditor name and address","Date liability incurred","Details of transaction","Remarks"),new float[]{25,75,55,110,65,100,55},liabilities);
            w.line("Individual loans not exceeding two months' basic pay (where applicable), or INR 1 lakh in other cases, need not be included. Include qualifying employer loans, GP Fund advances and loans on life policies or fixed deposits. Advances of pay and travelling allowance are excluded by the supplied template.",false);
            signature(w,submitted,profile);
            w.close(); doc.save(bytes); return bytes.toByteArray();
        } catch(IOException ex) {throw new IllegalStateException("Could not generate IPR PDF",ex);}
    }
    static void movableTable(Writer w,Map<?,?> form,Map<?,?> profile) throws IOException {
        var ownerKeys=new ArrayList<String>();ownerKeys.add("SELF");ownerKeys.add("SPOUSE");
        var ownerLabels=new ArrayList<String>();ownerLabels.add("Self");ownerLabels.add("Spouse");
        int child=0;
        for(Object item:list(profile,"dependents")){var d=(Map<?,?>)item;ownerKeys.add("DEPENDENT:"+d.get("id"));ownerLabels.add("Dependent "+(++child));}
        while(ownerKeys.size()<5){ownerKeys.add("EMPTY:"+ownerKeys.size());ownerLabels.add("Dependent "+(++child));}
        w.line("Amount in rupees. Categories without declared assets are shown as NIL.",false);
        for(int start=0;start<ownerKeys.size();start+=5){
            int end=Math.min(start+5,ownerKeys.size());
            if(start>0)w.line("Form II - additional dependent columns",true);
            var headers=new ArrayList<String>();headers.add("Sl. No.");headers.add("Description");headers.addAll(ownerLabels.subList(start,end));
            float[] widths=new float[headers.size()];Arrays.fill(widths,58);widths[0]=32;widths[1]=190;
            var rows=new ArrayList<List<String>>();
            for(int category=0;category<9;category++){
                var row=new ArrayList<String>();row.add(MOVABLE_NUMBERS[category]);row.add(MOVABLE_LABELS[category]);
                for(String key:ownerKeys.subList(start,end)){
                    boolean found=false;BigDecimal sum=BigDecimal.ZERO;
                    for(Object item:list(form,"movableAssets")){var a=(Map<?,?>)item;
                        if(key.equals(a.get("ownerKey"))&&MOVABLE_KEYS.get(category).contains(String.valueOf(a.get("category")))){
                            found=true;sum=sum.add(new BigDecimal(a.get("amount").toString()));
                        }
                    }
                    row.add(found?sum.toPlainString():"NIL");
                }
                rows.add(row);
            }
            w.table(headers,widths,rows);
        }
    }
    static List<?> list(Map<?,?> map,String key) {return map.get(key) instanceof List<?> items?items:List.of();}
    static String localDate(Object v) {try{return LocalDate.parse(v.toString()).format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));}catch(Exception ex){return value(v);}}
    static void signature(Writer w,Map<String,Object> s,Map<?,?> p) throws IOException {w.line("Date: "+date(s.get("submittedAt"))+" | Electronically declared by: "+value(p.get("name")),false);}
    static LinkedHashMap<String,String> fields() {
        var f=new LinkedHashMap<String,String>();
        f.put("type","Property type"); f.put("description","Description / identification"); f.put("address","Location / address");
        f.put("district","District");f.put("state","State");f.put("ownerKey","Held in the name of");f.put("ownershipShare","Ownership share (%)");
        f.put("acquiredOn","Acquisition date");f.put("acquisitionMode","How acquired");f.put("acquiredFrom","Acquired from / relationship");
        f.put("presentValue","Present value (INR)");f.put("valuationNote","Valuation note");f.put("annualIncome","Annual income (INR)");
        f.put("sourceOfFunds","Source of funds");f.put("permissionReference","Permission / intimation reference");f.put("remarks","Remarks");return f;
    }
    static String owner(Map<?,?> profile,String key) {
        if(key.equals("SELF")) return value(profile.get("name"))+" (Self)";
        if(key.equals("SPOUSE")) return value(profile.get("spouseName"))+" (Spouse)";
        for(Object item:(List<?>)profile.get("dependents")) {var d=(Map<?,?>)item;if(key.equals("DEPENDENT:"+d.get("id"))) return value(d.get("name"))+" ("+d.get("relationship")+")";}
        return key;
    }
    static String value(Object v) {return v==null || v.toString().isBlank()?"Not recorded":v.toString();}
    static String label(String s) {String result=s.replaceAll("([A-Z])"," $1").trim();return result.isEmpty()?result:Character.toUpperCase(result.charAt(0))+result.substring(1);}
    static String date(Object v) {
        Instant instant=v instanceof java.sql.Timestamp t?t.toInstant():Instant.parse(v.toString());
        return instant.atZone(IprService.IST).format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss 'IST'"));
    }
    static final class Writer implements AutoCloseable {
        final PDDocument doc; PDPageContentStream stream; float y; int page;
        PDRectangle pageSize=PDRectangle.A4;String section="IPR";
        final PDFont normal;
        final PDFont bold;
        Writer(PDDocument doc) throws IOException {
            this.doc=doc;
            String configured=System.getenv("HRMS_IPR_PDF_FONT");
            String configuredBold=System.getenv("HRMS_IPR_PDF_BOLD_FONT");
            normal=font(doc,configured,List.of("C:/Windows/Fonts/arial.ttf","/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"),false);
            bold=font(doc,configuredBold,List.of("C:/Windows/Fonts/arialbd.ttf","/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"),true);
        }
        static PDFont font(PDDocument doc,String configured,List<String> defaults,boolean bold) throws IOException {
            if(configured!=null && !configured.isBlank()) return PDType0Font.load(doc,Path.of(configured).toFile());
            for(String name:defaults) if(Files.isRegularFile(Path.of(name))) return PDType0Font.load(doc,Path.of(name).toFile());
            return new PDType1Font(bold?Standard14Fonts.FontName.HELVETICA_BOLD:Standard14Fonts.FontName.HELVETICA);
        }
        void next() throws IOException {
            close();PDPage p=new PDPage(pageSize);doc.addPage(p);stream=new PDPageContentStream(doc,p);y=pageSize.getHeight()-44;page++;
            stream.beginText();stream.setFont(normal,8);stream.newLineAtOffset(44,28);stream.showText("JCI HRMS | Confidential IPR | "+section+" | Page "+page);stream.endText();
        }
        void section(String title,PDRectangle size) throws IOException {section=title;pageSize=size;next();line(title,true);}
        void line(String text,boolean heading) throws IOException {
            var font=heading?bold:normal; float size=heading?11:9;
            StringBuilder safe=new StringBuilder();
            for(int cp:text.codePoints().toArray()) {
                String c=new String(Character.toChars(cp));
                try {font.encode(c);safe.append(c);}catch(IllegalArgumentException ex){
                    throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("The PDF font does not support a character in the return. Configure HRMS_IPR_PDF_FONT and HRMS_IPR_PDF_BOLD_FONT with fonts covering the declared text.");
                }
            }
            StringBuilder line=new StringBuilder();
            for(String word:safe.toString().split("\\s+")) {
                // Break long tokens too, so addresses and reference numbers cannot run off-page.
                for(int offset=0;offset<word.length();) {
                    int end=Math.min(word.length(),offset+70);String part=word.substring(offset,end);
                    String candidate=line.isEmpty()?part:line+" "+part;
                    if(font.getStringWidth(candidate)/1000*size>pageSize.getWidth()-88 && !line.isEmpty()) {draw(line.toString(),font,size);line.setLength(0);}
                    if(!line.isEmpty()) line.append(' ');line.append(part);offset=end;
                }
            }
            draw(line.toString(),font,size);y-=heading?8:3;
        }
        void draw(String line,PDFont font,float size) throws IOException {
            if(stream==null || y<60) next();stream.beginText();stream.setFont(font,size);stream.newLineAtOffset(44,y);stream.showText(line);stream.endText();y-=14;
        }
        List<String> wrap(String raw,PDFont font,float size,float width) throws IOException {
            String source=raw==null?"":raw.replaceAll("\\s+"," ").trim();var lines=new ArrayList<String>();StringBuilder line=new StringBuilder();
            for(int cp:source.codePoints().toArray()) {
                String c=new String(Character.toChars(cp));
                try {font.encode(c);}catch(IllegalArgumentException ex){throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("Configure HRMS_IPR_PDF_FONT and HRMS_IPR_PDF_BOLD_FONT with fonts supporting the declared text.");}
                if(font.getStringWidth(line+c)/1000*size>width&&!line.isEmpty()) {
                    int space=line.lastIndexOf(" ");
                    if(space>0){lines.add(line.substring(0,space));line=new StringBuilder(line.substring(space+1));}
                    else{lines.add(line.toString());line.setLength(0);}
                }
                line.append(c);
            }
            if(!line.isEmpty()||lines.isEmpty())lines.add(line.toString().trim());return lines;
        }
        void table(List<String> headers,float[] ratios,List<List<String>> rows) throws IOException {
            float sum=0;for(float r:ratios)sum+=r;float[] widths=new float[ratios.length];for(int i=0;i<ratios.length;i++)widths[i]=(pageSize.getWidth()-88)*ratios[i]/sum;
            if(y<150)next();header(headers,widths);
            for(List<String> row:rows) {
                var cells=new ArrayList<List<String>>();int max=1;
                for(int i=0;i<widths.length;i++){var lines=wrap(row.get(i),normal,8,widths[i]-10);cells.add(lines);max=Math.max(max,lines.size());}
                int offset=0;
                while(offset<max) {
                    int capacity=(int)((y-65-12)/11);
                    if(capacity<1){next();header(headers,widths);capacity=(int)((y-65-12)/11);}
                    int take=Math.min(max-offset,capacity);float height=take*11+12;float x=44;
                    for(int i=0;i<widths.length;i++) {
                        stream.setStrokingColor(0.65f,0.7f,0.7f);stream.addRect(x,y-height,widths[i],height);stream.stroke();
                        var lines=cells.get(i);for(int n=0;n<take&&offset+n<lines.size();n++)text(lines.get(offset+n),normal,8,x+5,y-12-n*11);x+=widths[i];
                    }
                    y-=height;offset+=take;if(offset<max){next();header(headers,widths);}
                }
            }
            y-=16;
        }
        void header(List<String> headers,float[] widths) throws IOException {
            var cells=new ArrayList<List<String>>();int max=1;
            for(int i=0;i<widths.length;i++){var lines=wrap(headers.get(i),bold,8,widths[i]-10);cells.add(lines);max=Math.max(max,lines.size());}
            float height=max*11+14;if(y-height<100)next();float x=44;
            for(int i=0;i<widths.length;i++) {
                stream.setNonStrokingColor(0.92f,0.96f,0.93f);stream.addRect(x,y-height,widths[i],height);stream.fill();stream.setNonStrokingColor(0f,0f,0f);
                stream.setStrokingColor(0.65f,0.7f,0.7f);stream.addRect(x,y-height,widths[i],height);stream.stroke();
                var lines=cells.get(i);for(int n=0;n<lines.size();n++)text(lines.get(n),bold,8,x+5,y-12-n*11);x+=widths[i];
            }
            y-=height;
        }
        void text(String text,PDFont font,float size,float x,float baseline) throws IOException {stream.beginText();stream.setFont(font,size);stream.newLineAtOffset(x,baseline);stream.showText(text);stream.endText();}
        public void close() throws IOException {if(stream!=null){stream.close();stream=null;}}
    }
}
