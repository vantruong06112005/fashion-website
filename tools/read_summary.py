import json

with open('tools/backend_summary.json', 'r', encoding='utf-8') as f:
    d = json.load(f)

print(f"Total controllers: {len(d['controllers'])}")
for c in d['controllers']:
    print(f"  {c['class']}: {len(c['endpoints'])} endpoints (Base: {c['base_url']})")

print(f"\nTotal entities: {len(d['entities'])}")
for e in d['entities']:
    print(f"  {e['class']} -> table: {e['table']} ({e['relations_count']} relations)")

print(f"\nTotal enums: {len(d['enums'])}")
for en in d['enums']:
    print(f"  {en['name']}: {', '.join(en['values'])}")

print(f"\nError codes ({len(d['exceptions']['error_codes'])}):")
for ec in d['exceptions']['error_codes']:
    print(f"  {ec['code']}: {ec['name']} - {ec['message']} ({ec['status']})")

print(f"\nValidators:")
print("  Annotations:", d['validators']['annotations'])
print("  Validators:", d['validators']['validators'])

print(f"\nEvents and Workers:")
print("  Events:", d['events_workers']['events'])
print("  Workers:", d['events_workers']['workers'])
print("  Schedulers:", d['events_workers']['schedulers'])
