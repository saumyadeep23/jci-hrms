param([string]$RepositoryRoot = 'E:\jci-hrms-dev-env')
$ErrorActionPreference = 'Stop'
$outputDirectory = Join-Path $RepositoryRoot 'docs\pims'
$tablePredicate = @"
(table_name = 'employees' OR table_name LIKE 'employee_%' OR table_name LIKE 'post_%'
 OR table_name LIKE 'rp_%' OR table_name LIKE 'sanctioned_%' OR table_name LIKE 'seniority_%'
 OR table_name LIKE 'workforce_%' OR table_name LIKE 'recruitment_%' OR table_name LIKE 'personal_file_%'
 OR table_name LIKE 'personnel_%' OR table_name LIKE 'pims_%' OR table_name LIKE 'document_%'
 OR table_name LIKE 'retention_%' OR table_name LIKE 'privacy_%' OR table_name LIKE '%change_requests'
 OR table_name IN ('permissions','role_permissions','user_role_assignments','application_users','roles'))
"@
function Read-Catalogue([string]$query) {
    $result = & docker exec jci-hrms-local-db psql -X -v ON_ERROR_STOP=1 -U jcihrms_admin -d jcihrms -c "COPY ($query) TO STDOUT WITH CSV HEADER"
    if ($LASTEXITCODE -ne 0) { throw 'Metadata query failed; no successful snapshot claimed.' }
    return @($result | ConvertFrom-Csv)
}
function Escape-Cell($value) { return ([string]$value).Replace('|','\|').Replace("`r",' ').Replace("`n",' ') }
$columns = Read-Catalogue "SELECT table_name,column_name,ordinal_position,data_type,udt_name,character_maximum_length,numeric_precision,numeric_scale,is_nullable,column_default FROM information_schema.columns WHERE table_schema='public' AND $tablePredicate ORDER BY table_name,ordinal_position"
$constraints = Read-Catalogue "SELECT c.relname AS table_name, con.conname AS constraint_name, pg_get_constraintdef(con.oid) AS definition FROM pg_constraint con JOIN pg_class c ON c.oid=con.conrelid JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname='public' ORDER BY c.relname,con.conname"
$indexes = Read-Catalogue "SELECT tablename AS table_name,indexname,indexdef FROM pg_indexes WHERE schemaname='public' ORDER BY tablename,indexname"
$grants = Read-Catalogue "SELECT rp.role_code,rp.permission_code,p.description FROM role_permissions rp LEFT JOIN permissions p ON p.code=rp.permission_code WHERE rp.permission_code ~ '^(POST_|PIMS_|PERSONNEL_|PERSONAL_FILE_|SERVICE_BOOK_|SENIORITY_|WORKFORCE_|RECRUITMENT_)' ORDER BY rp.permission_code,rp.role_code"
$views = Read-Catalogue "SELECT table_name,view_definition FROM information_schema.views WHERE table_schema='public' AND (table_name LIKE '%post%' OR table_name LIKE '%establishment%' OR table_name LIKE '%seniority%') ORDER BY table_name"
$columns | Export-Csv -LiteralPath (Join-Path $outputDirectory 'PIMS_DATABASE_COLUMNS.csv') -NoTypeInformation -Encoding utf8
$grants | Export-Csv -LiteralPath (Join-Path $outputDirectory 'PIMS_ROLE_PERMISSION_GRANTS.csv') -NoTypeInformation -Encoding utf8
$lines = [System.Collections.Generic.List[string]]::new()
$lines.Add('# PIMS deployed database dictionary')
$lines.Add('')
$lines.Add('Metadata snapshot: 4 October 2026; operational jcihrms, public schema, Flyway V164. Metadata only; no employee or transaction rows exported. SQL type, nullability and defaults are exact catalogue values. Business meanings and events are documented in [PIMS module reference](PIMS_MODULE_REFERENCE.md).')
$lines.Add('')
$lines.Add('Coverage: employee/associated, post, sanctioned, R&P, workforce, recruitment, seniority, change requests, PIMS verification, personal-file/document/privacy/retention and core RBAC tables matching the documented prefixes. This is not a complete HRMS/payroll/bill schema inventory. Empty type attributes are not applicable.')
foreach ($group in ($columns | Group-Object table_name)) {
    $lines.Add(''); $lines.Add('## ' + $group.Name); $lines.Add('')
    $lines.Add('| Column | SQL type | Nullable | Default |'); $lines.Add('|---|---|---|---|')
    foreach ($column in $group.Group) {
        $type = $column.data_type
        if ($column.character_maximum_length) { $type += '(' + $column.character_maximum_length + ')' }
        elseif ($column.data_type -eq 'numeric') { $type += '(' + $column.numeric_precision + ',' + $column.numeric_scale + ')' }
        elseif ($column.data_type -eq 'USER-DEFINED') { $type += ': ' + $column.udt_name }
        $lines.Add('| ' + $column.column_name + ' | ' + (Escape-Cell $type) + ' | ' + $column.is_nullable + ' | ' + (Escape-Cell $column.column_default) + ' |')
    }
    $lines.Add(''); $lines.Add('Constraints:'); $lines.Add('')
    foreach ($constraint in ($constraints | Where-Object table_name -eq $group.Name)) { $lines.Add('- `' + $constraint.constraint_name + '`: ' + (Escape-Cell $constraint.definition)) }
    $lines.Add(''); $lines.Add('Indexes:'); $lines.Add('')
    foreach ($index in ($indexes | Where-Object table_name -eq $group.Name)) { $lines.Add('- `' + $index.indexname + '`: ' + (Escape-Cell $index.indexdef)) }
}
$lines.Add(''); $lines.Add('## Reporting views'); $lines.Add('')
foreach ($view in $views) { $lines.Add('### ' + $view.table_name); $lines.Add(''); $lines.Add('```sql'); $lines.Add($view.view_definition); $lines.Add('```'); $lines.Add('') }
$lines.Add('## Deployed role-to-permission catalogue'); $lines.Add('')
$lines.Add('These grants are permission catalogue configuration, not proof of an employee active role assignment. Service ownership, actor separation and scope checks still apply.'); $lines.Add('')
$lines.Add('| Permission | Roles | Definition |'); $lines.Add('|---|---|---|')
foreach ($grantGroup in ($grants | Group-Object permission_code)) { $lines.Add('| ' + $grantGroup.Name + ' | ' + (($grantGroup.Group.role_code | Sort-Object -Unique) -join ', ') + ' | ' + (Escape-Cell $grantGroup.Group[0].description) + ' |') }
[System.IO.File]::WriteAllLines((Join-Path $outputDirectory 'PIMS_DATABASE_DICTIONARY.md'), $lines, [System.Text.UTF8Encoding]::new($false))
$access = [System.Collections.Generic.List[string]]::new()
$access.Add('# PIMS controller access inventory'); $access.Add('')
$access.Add('Source snapshot: 4 October 2026. Exact mapping/security annotation lines from relevant controllers. Read mappings with the owning method; service checks, ownership and lifecycle rules are additional. File-level annotations and multiline mappings require consulting source. Recruitment is inventoried as existing code; expansion is out of scope.'); $access.Add('')
$controllerPath = Join-Path $RepositoryRoot 'backend\src\main\java\in\gov\jci\hrms\controller'
foreach ($file in (Get-ChildItem $controllerPath -Filter '*.java' | Where-Object Name -match 'Post|Rp|Seniority|Workforce|Recruitment|Pims|Personnel|Personal|ServiceBook|Employee|Qualification|Family|BankAccount|Establishment')) {
    $matches = Select-String -LiteralPath $file.FullName -Pattern '@(RequestMapping|GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping|PreAuthorize)'
    if ($matches) {
        $access.Add('## ' + $file.Name); $access.Add(''); $access.Add('```java')
        foreach ($match in $matches) { $access.Add(([string]$match.LineNumber) + ': ' + $match.Line.Trim()) }
        $access.Add('```'); $access.Add('')
    }
}
[System.IO.File]::WriteAllLines((Join-Path $outputDirectory 'PIMS_CONTROLLER_ACCESS.md'), $access, [System.Text.UTF8Encoding]::new($false))
Write-Output ('Generated dictionary for {0} tables / {1} columns; {2} catalogue grants.' -f (($columns.table_name | Sort-Object -Unique).Count),$columns.Count,$grants.Count)
