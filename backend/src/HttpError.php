<?php
declare(strict_types=1);

namespace LFA;

/** Thrown anywhere to produce a JSON error envelope {error:{code,message,fields?}}. */
final class HttpError extends \RuntimeException
{
    public function __construct(
        public readonly int $status,
        public readonly string $errorCode,
        string $message,
        public readonly array $fields = [],
    ) {
        parent::__construct($message);
    }

    public static function notFound(string $what = 'Resource'): self
    {
        return new self(404, 'not_found', "$what not found.");
    }

    public static function forbidden(string $msg = 'You do not have permission to do this.'): self
    {
        return new self(403, 'forbidden', $msg);
    }

    public static function validation(array $fields): self
    {
        return new self(422, 'validation_failed', 'Please correct the highlighted fields.', $fields);
    }
}
