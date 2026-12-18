"""Read-only CPF reconciliation against a PostgreSQL custom-format ledger snapshot."""

import argparse
import csv
import json
import os
import re
import subprocess
from collections import Counter, defaultdict
from datetime import date
from decimal import Decimal

PERIODS = {(2025, 11), (2026, 9), (2026, 10)}
SOURCE_AMOUNTS = ("emp", "jcpf", "vpf")
TARGET_AMOUNTS = ("ee_share_credit", "er_share_credit", "vpf_credit")
STATUSES = (
    "ALREADY_IMPORTED", "MISSING", "AMOUNT_MISMATCH", "DUPLICATE_SOURCE",
    "EMPLOYEE_NOT_FOUND", "AMBIGUOUS_MATCH", "SOURCE_INCOMPLETE",
    "ACCOUNTING_REVIEW_REQUIRED",
)
FINAL_TYPES = {
    "ANNUAL_INTEREST", "ANNUAL_INTEREST_REVERSAL",
    "INTERIM_SETTLEMENT_INTEREST", "FINAL_SETTLEMENT", "OPENING_BALANCE",
}
FIELDS = (
    "source_record_id", "source_row", "legacy_employee_id", "employee_code", "member_id", "contribution_month",
    "contribution_year", "source_employee_contribution", "source_employer_contribution",
    "source_vpf", "source_loan_components", "target_transaction_id",
    "target_employee_contribution", "target_employer_contribution", "target_vpf",
    "reconciliation_status", "difference_amount", "remarks",
)


def snapshot_rows(pg_restore, archive, table):
    output = subprocess.check_output(
        [pg_restore, "--data-only", "--table", table, "--file=-", archive],
        encoding="utf-8",
    )
    lines = iter(output.splitlines())
    for line in lines:
        if line.startswith(f"COPY public.{table} ("):
            headers = line.split(" (", 1)[1].split(") FROM stdin;", 1)[0].split(", ")
            for row in lines:
                if row == r"\.":
                    return
                yield dict(zip(headers, (None if value == r"\N" else value
                                         for value in row.split("\t")), strict=True))
    raise ValueError(f"Missing or unsupported COPY data for {table}")


def live_tables(psql, service):
    """Read the reconciliation inputs under one consistent PostgreSQL snapshot."""
    sql = """
        BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
        SELECT json_build_object(
            'employees', (SELECT json_agg(e) FROM (
                SELECT id, employee_code FROM public.employees
            ) e),
            'cpf_trust_member_ledger_entries', (SELECT json_agg(l) FROM (
                SELECT id, employee_id, entry_type, sal_year, sal_month, value_date,
                       ee_share_credit, er_share_credit, vpf_credit, reference_doc_no
                  FROM public.cpf_trust_member_ledger_entries
            ) l),
            'cpf_annual_interest_runs', (SELECT json_agg(r) FROM (
                SELECT id, fin_year, status, scope, member_employee_id
                  FROM public.cpf_annual_interest_runs
            ) r),
            'terminal_settlements', (SELECT json_agg(s) FROM (
                SELECT id, employee_id, status FROM public.terminal_settlements
            ) s)
        );
        ROLLBACK;
    """
    output = subprocess.check_output(
        [psql, "-X", "-w", "-qAt", "-v", "ON_ERROR_STOP=1", "-c", sql],
        encoding="utf-8", env={**os.environ, "PGSERVICE": service, "PGCLIENTENCODING": "UTF8"},
    )
    return {
        table: [{key: str(value) if value is not None else None for key, value in row.items()}
                for row in rows or []]
        for table, rows in json.loads(output, parse_float=Decimal).items()
    }


def read_csv(path, required):
    if path is None:
        return []
    with open(path, encoding="utf-8-sig", newline="") as handle:
        reader = csv.DictReader(handle)
        headers = [field.strip().lower() for field in reader.fieldnames or []]
        if len(set(headers)) != len(headers) or not set(required).issubset(headers):
            raise ValueError(f"Invalid headers in {path}. Required fields are {', '.join(required)}")
        reader.fieldnames = headers
        rows = []
        for row in reader:
            if None in row or None in row.values():
                raise ValueError(f"Ragged CSV row at line {reader.line_num} in {path}")
            rows.append({key: value.strip() for key, value in row.items()})
        return rows


def period(row, year="year", month="month"):
    try:
        value = int(row[year]), int(row[month])
        date(*value, 1)
        return value
    except (TypeError, ValueError):
        return None


def amounts(row, keys):
    if not all(re.fullmatch(r"[+-]?\d{1,10}(?:\.\d{1,2})?", row.get(key) or "")
               for key in keys):
        return None
    return tuple(Decimal(row[key]) for key in keys)


def reconcile(source, employees, ledger, reviews, interest_runs, settlements):
    by_code = defaultdict(list)
    for employee in employees:
        by_code[employee["employee_code"]].append(employee)
    reviewed = defaultdict(list)
    for review in reviews:
        reviewed[review["emp_id"], period(review)].append(review)
    member_settlements = defaultdict(list)
    for settlement in settlements:
        if settlement["status"] in {"APPROVED", "DISBURSED"}:
            member_settlements[settlement["employee_id"]].append(settlement)
    monthly = defaultdict(list)
    member_entries = defaultdict(list)
    references = defaultdict(list)
    for entry in ledger:
        member_entries[entry["employee_id"]].append(entry)
        if entry["entry_type"] == "PAYROLL_MONTHLY":
            monthly[entry["employee_id"], period(entry, "sal_year", "sal_month")].append(entry)
        if entry["reference_doc_no"] and entry["reference_doc_no"] != "LEGACY_IMPORT":
            references[entry["reference_doc_no"]].append(entry)

    source_keys = Counter((row["emp_id"], period(row)) for row in source)
    source_refs = Counter(row["source_record_id"] for row in source if row.get("source_record_id"))
    resolved_keys = Counter(
        (reviewed[row["emp_id"], period(row)][0]["employee_code"], period(row))
        for row in source if len(reviewed[row["emp_id"], period(row)]) == 1
    )
    report = []
    proposals = []
    for source_row, row in enumerate(source, start=1):
        legacy_id = row["emp_id"]
        source_period = period(row)
        source_amounts = amounts(row, SOURCE_AMOUNTS)
        source_ref = row.get("source_record_id", "")
        review_rows = reviewed[legacy_id, source_period]
        review = review_rows[0] if len(review_rows) == 1 else {}
        code = review.get("employee_code", "")
        members = by_code[code]
        member_id = members[0]["id"] if len(members) == 1 else ""
        candidates = monthly[member_id, source_period]
        target = candidates[0] if len(candidates) == 1 else {}
        target_amounts = amounts(target, TARGET_AMOUNTS)
        components = {key: value for key, value in row.items()
                      if key.startswith(("sanc_", "nrw_", "cpf_inst", "cpf_int"))}
        difference = ""
        if not legacy_id or source_period is None or source_amounts is None:
            status, reason = "SOURCE_INCOMPLETE", "Missing or invalid employee, period or contribution amounts"
        elif (source_keys[legacy_id, source_period] > 1 or source_refs[source_ref] > 1
              or (code and resolved_keys[code, source_period] > 1)):
            status, reason = "DUPLICATE_SOURCE", "Repeated source employee/period, mapped member/period or reference"
        elif len(review_rows) > 1 or len(members) > 1:
            status, reason = "AMBIGUOUS_MATCH", "Multiple employee mapping records"
        elif not member_id:
            status, reason = "EMPLOYEE_NOT_FOUND", "No verified legacy-to-HRMS employee mapping"
        elif len(candidates) > 1 or any(entry is not target for entry in references[source_ref]):
            status, reason = "AMBIGUOUS_MATCH", "Multiple monthly postings or conflicting source reference"
        elif target and target_amounts:
            difference = sum(source_amounts) - sum(target_amounts)
            if source_amounts == target_amounts:
                status, reason = "ALREADY_IMPORTED", "All three contribution credits match"
            else:
                status, reason = "AMOUNT_MISMATCH", "One or more contribution credits differ"
        elif target:
            status, reason = "AMBIGUOUS_MATCH", "Target credit amounts could not be read"
        elif (review.get("eligible") != "YES" or not review.get("evidence")
              or review.get("monthly_contribution") != "YES"
              or any(value < 0 for value in source_amounts) or sum(source_amounts) <= 0):
            status, reason = "SOURCE_INCOMPLETE", "Monthly contribution and period eligibility require evidence"
        else:
            year, month = source_period
            month_start = date(year, month, 1)
            fin_year_start = year if month >= 4 else year - 1
            fin_year = f"{fin_year_start}-{fin_year_start + 1}"
            dependencies = sorted({
                entry["entry_type"] for entry in member_entries[member_id]
                if entry["entry_type"] in FINAL_TYPES
                and date.fromisoformat(entry["value_date"]) >= month_start
            })
            for run in interest_runs:
                if (run["fin_year"] >= fin_year and run["status"] in {"POSTED", "CALCULATED"}
                        and (run["scope"] == "ALL_MEMBERS" or run["member_employee_id"] == member_id)):
                    dependencies.append(f"{run['fin_year']} interest run {run['id']} ({run['status']})")
            for settlement in member_settlements[member_id]:
                dependencies.append(f"Terminal settlement {settlement['id']} ({settlement['status']})")
            if dependencies:
                status, reason = "ACCOUNTING_REVIEW_REQUIRED", ", ".join(dependencies)
            else:
                status, reason = "MISSING", "Verified source credit has no monthly posting in this snapshot"
                difference = sum(source_amounts)
                if source_period not in PERIODS:
                    reason += ". Outside requested import months"

        result = dict(zip(FIELDS, (
            source_ref, source_row, legacy_id, code, member_id, source_period[1] if source_period else row["month"],
            source_period[0] if source_period else row["year"], *(row[key] for key in SOURCE_AMOUNTS),
            json.dumps(components, sort_keys=True),
            "|".join(entry["id"] for entry in candidates),
            *(target.get(key, "") for key in TARGET_AMOUNTS), status, difference, reason,
        ), strict=True))
        report.append(result)
        if status == "MISSING" and source_period in PERIODS:
            proposals.append(result)
    return report, proposals


def write_csv(path, rows, fields=FIELDS):
    with path.open("x", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        writer.writerows(rows)


def main():
    from pathlib import Path

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pg-restore", default="pg_restore")
    parser.add_argument("--psql", default="psql")
    target = parser.add_mutually_exclusive_group(required=True)
    target.add_argument("--ledger-snapshot")
    target.add_argument("--live-service", help="libpq service configured for read-only ledger access")
    parser.add_argument("--source-csv", help="Legacy JCI_MONTHLY_PF_AC_DETAILS export")
    parser.add_argument("--review-csv", help="Verified dated legacy employee mapping and eligibility")
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()

    source = read_csv(args.source_csv, ("emp_id", "year", "month", *SOURCE_AMOUNTS))
    reviews = read_csv(args.review_csv, (
        "emp_id", "year", "month", "employee_code", "eligible", "monthly_contribution", "evidence",
    ))
    tables = live_tables(args.psql, args.live_service) if args.live_service else None

    def load(table):
        if tables is not None:
            return tables[table]
        return list(snapshot_rows(args.pg_restore, args.ledger_snapshot, table))

    ledger = load("cpf_trust_member_ledger_entries")
    employees = load("employees")
    interest_runs = load("cpf_annual_interest_runs")
    settlements = load("terminal_settlements")
    report, proposals = reconcile(source, employees, ledger, reviews, interest_runs, settlements)
    source_counts = Counter(period(row) for row in source)
    monthly = Counter(period(row, "sal_year", "sal_month") for row in ledger
                      if row["entry_type"] == "PAYROLL_MONTHLY")
    statuses = Counter(row["reconciliation_status"] for row in report)
    summary = {
        "ledger_snapshot": str(Path(args.ledger_snapshot).resolve()) if args.ledger_snapshot else None,
        "live_service": args.live_service,
        "source_csv_supplied": args.source_csv is not None,
        "source_coverage_verified": False,
        "total_source_records": len(source),
        "statuses": {status: statuses[status] for status in STATUSES},
        "proposed_count": len(proposals),
        "periods": {
            f"{year:04d}-{month:02d}": {
                "source_rows": source_counts[year, month],
                "target_monthly_entries": monthly[year, month],
                "coverage_status": "UNVERIFIED" if source_counts[year, month] else "SOURCE_INCOMPLETE",
            } for year, month in sorted(PERIODS)
        },
        "interest_runs": [
            {key: run[key] for key in ("id", "fin_year", "status", "scope")}
            for run in interest_runs if run["fin_year"] >= "2025-2026"
        ],
    }
    args.output_dir.mkdir(parents=True, exist_ok=False)
    write_csv(args.output_dir / "reconciliation.csv", report)
    write_csv(args.output_dir / "proposed-import.csv", proposals)
    employee_codes = {employee["id"]: employee["employee_code"] for employee in employees}
    target_fields = ("employee_code", "employee_id", "id", "sal_year", "sal_month",
                     "value_date", *TARGET_AMOUNTS, "reference_doc_no")
    target_rows = (
        {**{key: entry[key] for key in target_fields if key != "employee_code"},
         "employee_code": employee_codes.get(entry["employee_id"], "")}
        for entry in ledger
        if entry["entry_type"] == "PAYROLL_MONTHLY"
        and period(entry, "sal_year", "sal_month") in PERIODS
    )
    write_csv(args.output_dir / "target-monthly-postings.csv", target_rows, target_fields)
    rendered = json.dumps(summary, indent=2)
    (args.output_dir / "summary.json").write_text(rendered + "\n", encoding="utf-8")
    print(rendered)


if __name__ == "__main__":
    main()
