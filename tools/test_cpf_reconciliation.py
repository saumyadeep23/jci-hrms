import unittest
from decimal import Decimal

from cpf_reconciliation import reconcile


class ReconciliationTest(unittest.TestCase):
    def setUp(self):
        self.employee = {"employee_code": "E07", "id": "92"}
        self.source = {"emp_id": "007", "year": "2025", "month": "11", "emp": "100.00",
                       "jcpf": "80", "vpf": "10", "cpf_inst": "24", "cpf_int": "4",
                       "sanc_nrw_emp": "50", "source_record_id": "PF-007-202511"}
        self.review = {"emp_id": "007", "year": "2025", "month": "11", "employee_code": "E07",
                       "eligible": "YES", "monthly_contribution": "YES", "evidence": "Payroll review"}
        self.posting = {"employee_id": "92", "id": "19", "entry_type": "PAYROLL_MONTHLY",
                        "sal_year": "2025", "sal_month": "11", "value_date": "2025-12-01",
                        "ee_share_credit": "100", "er_share_credit": "80.00", "vpf_credit": "10",
                        "reference_doc_no": "LEGACY_IMPORT"}

    def compare(self, postings=(), source=None, reviews=None, interest=(), settlements=()):
        return reconcile(
            [self.source] if source is None else source, [self.employee], postings,
            [self.review] if reviews is None else reviews, interest, settlements,
        )

    def status(self, expected, **kwargs):
        report, proposed = self.compare(**kwargs)
        self.assertTrue(report)
        self.assertEqual({row["reconciliation_status"] for row in report}, {expected})
        if expected != "MISSING":
            self.assertEqual(proposed, [])
        return report[0]

    def test_existing_contribution_uses_salary_period(self):
        result = self.status("ALREADY_IMPORTED", postings=[self.posting])
        self.assertEqual(result["target_transaction_id"], "19")
        self.assertEqual(result["member_id"], "92")

    def test_missing_requested_months(self):
        for year, month in [("2025", "11"), ("2026", "9"), ("2026", "10")]:
            with self.subTest(year=year, month=month):
                source = dict(self.source, year=year, month=month)
                review = dict(self.review, year=year, month=month)
                report, proposals = self.compare(source=[source], reviews=[review])
                self.assertEqual(report, proposals)
                self.assertEqual(report[0]["reconciliation_status"], "MISSING")
                self.assertEqual(report[0]["difference_amount"], Decimal("190"))
                self.assertIn('"cpf_inst": "24"', report[0]["source_loan_components"])
                self.assertIn('"sanc_nrw_emp": "50"', report[0]["source_loan_components"])

    def test_equal_totals_with_component_mismatch(self):
        result = self.status("AMOUNT_MISMATCH", postings=[
            dict(self.posting, ee_share_credit="101", er_share_credit="79"),
        ])
        self.assertEqual(result["difference_amount"], 0)

    def test_duplicate_source(self):
        self.status("DUPLICATE_SOURCE", source=[self.source, dict(self.source)])

    def test_employee_mapping_is_required(self):
        self.status("EMPLOYEE_NOT_FOUND", reviews=[])

    def test_multiple_target_rows_are_ambiguous(self):
        self.status("AMBIGUOUS_MATCH", postings=[self.posting, dict(self.posting, id="20")])

    def test_conflicting_source_reference_is_ambiguous(self):
        self.status("AMBIGUOUS_MATCH", postings=[
            dict(self.posting, sal_month="12", reference_doc_no=self.source["source_record_id"]),
        ])

    def test_blank_amount_is_incomplete(self):
        self.status("SOURCE_INCOMPLETE", source=[dict(self.source, vpf="")])

    def test_missing_eligibility_evidence_is_incomplete(self):
        self.status("SOURCE_INCOMPLETE", reviews=[dict(self.review, evidence="")])

    def test_posted_interest_blocks_proposal(self):
        self.status("ACCOUNTING_REVIEW_REQUIRED", interest=[
            {"id": "8", "fin_year": "2025-2026", "status": "POSTED", "scope": "ALL_MEMBERS"},
        ])

    def test_approved_settlement_blocks_proposal(self):
        self.status("ACCOUNTING_REVIEW_REQUIRED", settlements=[
            {"id": "3", "employee_id": "92", "status": "APPROVED"},
        ])

    def test_opening_balance_after_insertion_blocks_proposal(self):
        self.status("ACCOUNTING_REVIEW_REQUIRED", postings=[
            dict(self.posting, entry_type="OPENING_BALANCE"),
        ])

    def test_other_month_is_reconciled_but_not_proposed(self):
        report, proposals = self.compare(source=[dict(self.source, month="10")],
                                         reviews=[dict(self.review, month="10")])
        self.assertEqual(report[0]["reconciliation_status"], "MISSING")
        self.assertEqual(proposals, [])

    def test_absent_source_creates_no_candidate(self):
        self.assertEqual(self.compare(source=[]), ([], []))


if __name__ == "__main__":
    unittest.main()
