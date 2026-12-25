-- Synthetic routing examples. Run explicitly after the backend applies Flyway V2.
BEGIN;

-- Stop names are not unique. Serialize seed runs and other stop writes while resolving names.
LOCK TABLE bus_management.stops IN SHARE ROW EXCLUSIVE MODE;

WITH stop_examples(stop_key, name_en, name_de, name_ar, active) AS (
    VALUES
        ('station', 'Riverton Central Station', 'Riverton Hauptbahnhof', 'محطة ريفرتون المركزية', true),
        ('market', 'Riverton Market Square', 'Riverton Marktplatz', 'ساحة سوق ريفرتون', true),
        ('library', 'Riverton Library', 'Riverton Bibliothek', 'مكتبة ريفرتون', true),
        ('campus', 'Riverton North Campus', 'Riverton Nordcampus', 'حرم ريفرتون الشمالي', true),
        ('park', 'Riverton Riverside Park', 'Riverton Uferpark', 'حديقة ريفرتون النهرية', true),
        ('sports', 'Riverton Sports Centre', 'Riverton Sportzentrum', 'مركز ريفرتون الرياضي', true),
        ('terminal', 'Riverton Airport Terminal', 'Riverton Flughafenterminal', 'مبنى مطار ريفرتون', true),
        ('annex', 'Riverton Old Terminal', 'Riverton Altes Terminal', 'مبنى مطار ريفرتون القديم', false)
),
route_examples(code, stop_keys, active) AS (
    VALUES
        ('DEMO-R1', ARRAY['station', 'market', 'library', 'campus'], true),
        ('DEMO-R2', ARRAY['campus', 'park', 'sports', 'station'], true),
        ('DEMO-R3', ARRAY['station', 'terminal', 'annex'], false)
),
existing_stops AS (
    SELECT example.stop_key, min(stop.id) AS id
    FROM stop_examples example
    JOIN bus_management.stops stop USING (name_en)
    GROUP BY example.stop_key
),
inserted_stops AS (
    INSERT INTO bus_management.stops (name_en, name_de, name_ar, active)
    SELECT name_en, name_de, name_ar, active
    FROM stop_examples example
    WHERE NOT EXISTS (SELECT 1 FROM existing_stops WHERE stop_key = example.stop_key)
    RETURNING id, name_en
),
stop_ids AS (
    SELECT stop_key, id FROM existing_stops
    UNION ALL
    SELECT example.stop_key, inserted.id
    FROM inserted_stops inserted
    JOIN stop_examples example USING (name_en)
),
inserted_routes AS (
    INSERT INTO bus_management.routes
        (code, source_en, source_de, source_ar, destination_en, destination_de, destination_ar, active)
    SELECT route.code, origin.name_en, origin.name_de, origin.name_ar,
           destination.name_en, destination.name_de, destination.name_ar, route.active
    FROM route_examples route
    JOIN stop_examples origin ON origin.stop_key = route.stop_keys[1]
    JOIN stop_examples destination ON destination.stop_key = route.stop_keys[cardinality(route.stop_keys)]
    ON CONFLICT ON CONSTRAINT uq_routes_code DO NOTHING
    RETURNING id, code
),
inserted_links AS (
    INSERT INTO bus_management.route_stops (route_id, position, stop_id)
    SELECT route.id, ordered.position - 1, stop.id
    FROM inserted_routes route
    JOIN route_examples example USING (code)
    CROSS JOIN LATERAL unnest(example.stop_keys) WITH ORDINALITY AS ordered(stop_key, position)
    JOIN stop_ids stop USING (stop_key)
    RETURNING route_id
)
SELECT (SELECT count(*) FROM inserted_stops) AS inserted_stops,
       (SELECT count(*) FROM inserted_routes) AS inserted_routes,
       (SELECT count(*) FROM inserted_links) AS inserted_route_stops;

COMMIT;
