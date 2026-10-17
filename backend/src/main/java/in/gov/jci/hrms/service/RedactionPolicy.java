package in.gov.jci.hrms.service;
public record RedactionPolicy(boolean required, String version) { public static RedactionPolicy none(){return new RedactionPolicy(false,"NONE");} }
