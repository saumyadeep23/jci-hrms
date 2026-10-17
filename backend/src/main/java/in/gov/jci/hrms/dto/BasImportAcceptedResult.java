package in.gov.jci.hrms.dto;

/** Returned immediately on upload: the workbook has been read and queued, not yet processed. Poll the batch's progress endpoint for outcome. */
public record BasImportAcceptedResult(Long batchId, String originalFilename, int rowsRead) { }
