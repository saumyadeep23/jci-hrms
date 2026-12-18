package in.gov.jci.hrms.ipr;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class IprModels {
    private IprModels() {}
    public record CycleRequest(@Min(2000) @Max(2200) int reportingYear, @NotNull Instant deadline,
            @NotBlank @Size(max=250) String emailSubject, @NotBlank @Size(max=20000) String emailBody) {}
    public record Property(@NotNull String id, @NotBlank @Size(max=40) String type,
            @NotBlank @Size(max=2000) String description, @NotBlank @Size(max=2000) String address,
            @NotBlank @Size(max=100) String district, @NotBlank @Size(max=100) String state,
            @NotBlank @Size(max=80) String ownerKey, @NotNull @DecimalMin("0.01") @DecimalMax("100") BigDecimal ownershipShare,
            @NotNull LocalDate acquiredOn, @NotBlank @Size(max=60) String acquisitionMode,
            @Size(max=2000) String acquiredFrom, @DecimalMin("0") BigDecimal presentValue,
            @Size(max=1000) String valuationNote, @NotNull @DecimalMin("0") BigDecimal annualIncome,
            @NotBlank @Size(max=2000) String sourceOfFunds, @Size(max=2000) String permissionReference,
            @Size(max=2000) String remarks,
            @NotBlank @Size(max=200) String area, @NotBlank @Size(max=200) String natureOfLand,
            @NotBlank @Size(max=1000) String extentOfInterest, @NotNull @DecimalMin("0") BigDecimal acquisitionCost) {
        public Property(String id,String type,String description,String address,String district,String state,String ownerKey,BigDecimal ownershipShare,
                LocalDate acquiredOn,String acquisitionMode,String acquiredFrom,BigDecimal presentValue,String valuationNote,BigDecimal annualIncome,
                String sourceOfFunds,String permissionReference,String remarks) {
            this(id,type,description,address,district,state,ownerKey,ownershipShare,acquiredOn,acquisitionMode,acquiredFrom,presentValue,valuationNote,annualIncome,
                sourceOfFunds,permissionReference,remarks,"Not applicable","Not applicable","Ownership",BigDecimal.ZERO);
        }
    }
    public record MovableAsset(@NotNull String id,@NotBlank @Size(max=40) String category,@NotBlank @Size(max=80) String ownerKey,
            @NotBlank @Size(max=2000) String description,@NotNull @DecimalMin("0") BigDecimal amount,
            @NotNull @DecimalMin("0.01") @DecimalMax("100") BigDecimal ownershipShare,
            @Size(max=1000) String institution,@Size(max=1000) String branch,LocalDate investmentDate,@Size(max=1000) String scheme,
            @Size(max=200) String registrationNumber,@Min(1900) @Max(2200) Integer purchaseYear,@Size(max=200) String weight,@Size(max=2000) String remarks) {}
    public record Liability(@NotNull String id,@NotBlank @Size(max=80) String debtorKey,@NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotBlank @Size(max=2000) String creditorAddress,@NotNull LocalDate incurredOn,
            @NotBlank @Size(max=2000) String transactionDetails,@Size(max=2000) String remarks) {}
    public record Form(boolean nilReturn, @NotNull @Size(max=100) @Valid List<Property> properties, boolean declaration,
            boolean nilMovables,@NotNull @Size(max=200) @Valid List<MovableAsset> movableAssets,
            boolean nilLiabilities,@NotNull @Size(max=100) @Valid List<Liability> liabilities) {
        public Form(boolean nilReturn,List<Property> properties,boolean declaration) {
            this(nilReturn,properties,declaration,true,List.of(),true,List.of());
        }
    }
    // Draft fields may be incomplete; full Jakarta validation is applied only on publication.
    public record SaveRequest(@PositiveOrZero long version, @NotNull Form form) {}
}
