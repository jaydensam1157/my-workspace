BANK DATABASE – JSON COLLECTION DATA

Files and document counts:
- branches.json: 20 documents
- customers.json: 25 documents
- accounts.json: 25 documents
- transactions.json: 30 documents
- loans.json: 20 documents

Database name: bank

Import from the folder containing these files:
mongoimport --db bank --collection branches --file branches.json --jsonArray
mongoimport --db bank --collection customers --file customers.json --jsonArray
mongoimport --db bank --collection accounts --file accounts.json --jsonArray
mongoimport --db bank --collection transactions --file transactions.json --jsonArray
mongoimport --db bank --collection loans --file loans.json --jsonArray

The files use MongoDB Extended JSON for date fields ($date), so mongoimport
imports those fields as BSON Date values rather than ordinary strings.

Relationship references match the Bank Database ER structure:
- customers.branch_id -> branches._id
- accounts.customer_id -> customers._id
- accounts.branch_id -> branches._id
- transactions.account_id -> accounts._id
- loans.customer_id -> customers._id

All records are fictional sample data. Coordinates are illustrative.
