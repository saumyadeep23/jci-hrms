package in.gov.jci.hrms.ipr;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.nio.file.*;
import static org.assertj.core.api.Assertions.*;

class IprPdfServiceTest {
    Map<String,Object> submission(boolean nil,int count) {
        var properties=new ArrayList<Map<String,Object>>();
        for(int i=0;i<count;i++) properties.add(Map.of("description","Property "+i,"address","Long address ".repeat(40),"ownerKey","SELF","annualIncome",100,"acquiredOn","2020-01-01"));
        return Map.of("reference","IPR/2025/123","reportingYear",2025,"revision",2,"submittedAt","2026-01-30T12:00:00Z","firstSubmittedAt","2026-01-29T12:00:00Z",
            "profile",Map.of("employeeCode","2820","name","Employee Test","spouseName","Spouse","dependents",List.of()),
            "form",Map.of("nilReturn",nil,"properties",properties));
    }
    @Test void submittedNilPdfContainsReceiptAndDeclaration() throws Exception {
        byte[] bytes=new IprPdfService().generate(submission(true,0));
        try(var doc=Loader.loadPDF(bytes)) {
            String text=new PDFTextStripper().getText(doc);
            assertThat(text).contains("IPR/2025/123","31 December 2025","30-01-2026 17:30:00 IST","Employee Test","NIL","DECLARATION");
        }
    }
    @Test void longReturnsPaginateWithoutLosingLastProperty() throws Exception {
        try(var doc=Loader.loadPDF(new IprPdfService().generate(submission(false,15)))) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            assertThat(new PDFTextStripper().getText(doc)).contains("Property 14","DECLARATION");
        }
    }
    @Test void allNineMovableCategoriesAndOwnerColumnsRemainWhenNil() throws Exception {
        var data=new LinkedHashMap<>(submission(true,0));
        data.put("form",Map.of("nilReturn",true,"properties",List.of(),"nilMovables",true,"movableAssets",List.of(),"nilLiabilities",true,"liabilities",List.of()));
        byte[] bytes=new IprPdfService().generate(data);
        try(var doc=Loader.loadPDF(bytes)){
            var stripper=new PDFTextStripper();stripper.setStartPage(3);stripper.setEndPage(3);
            String text=stripper.getText(doc).replaceAll("\\s+"," ");
            for(String number:IprPdfService.MOVABLE_NUMBERS)assertThat(text).contains(number);
            assertThat(text).contains("Self","Spouse","Dependent 1","Dependent 2","Dependent 3","Any other movable assets");
            assertThat(text.split("NIL",-1).length-1).isGreaterThanOrEqualTo(45);
        }
        Path folder=Path.of("target","ipr-review");Files.createDirectories(folder);Files.write(folder.resolve("IPR-nil-movable-sample.pdf"),bytes);
    }
    @Test void fullPacketIncludesAllFormsAndLandscapePropertyTable() throws Exception {
        var data=new LinkedHashMap<>(submission(false,1));
        var form=new LinkedHashMap<String,Object>();
        form.put("nilReturn",false);form.put("nilMovables",false);form.put("nilLiabilities",false);
        form.put("properties",List.of(Map.ofEntries(Map.entry("type","HOUSE"),Map.entry("description","Residential house"),Map.entry("address","Plot 12, New Town, Kolkata"),Map.entry("district","North 24 Parganas"),Map.entry("state","West Bengal"),Map.entry("ownerKey","SELF"),Map.entry("area","1200 square feet"),Map.entry("natureOfLand","Residential"),Map.entry("extentOfInterest","Ownership"),Map.entry("ownershipShare",50),Map.entry("acquiredOn","2020-04-01"),Map.entry("acquisitionMode","PURCHASE"),Map.entry("acquiredFrom","Seller, Kolkata; no relationship"),Map.entry("acquisitionCost",2000000),Map.entry("presentValue",3000000),Map.entry("annualIncome",120000),Map.entry("sourceOfFunds","Savings and home loan"),Map.entry("remarks","Jointly held"))));
        form.put("movableAssets",List.of(Map.of("id","asset","category","BANK_DEPOSIT","description","Savings deposit","ownerKey","SELF","amount",100000,"ownershipShare",100,"institution","Example Bank","branch","Kolkata","investmentDate","2020-01-01","scheme","Savings")));
        form.put("liabilities",List.of(Map.of("debtorKey","SELF","amount",1000000,"creditorAddress","Example Bank, Kolkata","incurredOn","2020-04-01","transactionDetails","Home loan","remarks","Outstanding as declared")));
        data.put("form",form);
        byte[] bytes=new IprPdfService().generate(data);
        try(var doc=Loader.loadPDF(bytes)) {
            assertThat(doc.getNumberOfPages()).isGreaterThanOrEqualTo(5);
            assertThat(new PDFTextStripper().getText(doc).replaceAll("\\s+"," ")).contains("FORM No. I","FORM No. II","FORM No. III","FORM No. IV","Example Bank","Residential house","1200 square feet","Home loan");
            assertThat(java.util.stream.StreamSupport.stream(doc.getPages().spliterator(),false).anyMatch(p->p.getMediaBox().getWidth()>p.getMediaBox().getHeight())).isTrue();
        }
        Path folder=Path.of("target","ipr-review");Files.createDirectories(folder);Files.write(folder.resolve("IPR-submitted-sample.pdf"),bytes);
    }
}
