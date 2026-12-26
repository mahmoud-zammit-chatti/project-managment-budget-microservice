ALTER TABLE reviews ADD COLUMN suggested_category_id uuid REFERENCES categories(id);
ALTER TABLE reviews ADD COLUMN suggestion_confidence double precision;
ALTER TABLE reviews ADD COLUMN suggestion_model_version varchar(255);
ALTER TABLE reviews ADD COLUMN suggestion_explanation text;

ALTER TABLE reviews ADD CONSTRAINT review_suggestion_confidence_valid CHECK (
    suggestion_confidence IS NULL OR (
        suggestion_confidence <> 'NaN'::double precision
        AND suggestion_confidence >= 0
        AND suggestion_confidence <= 1
    )
);
