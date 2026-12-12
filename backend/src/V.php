<?php
declare(strict_types=1);

namespace LFA;

/** Tiny validator: V::check($data, ['title' => 'required|max:190', 'due_at' => 'required|datetime']) */
final class V
{
    public static function check(array $data, array $rules): array
    {
        $errors = [];
        $out = [];
        foreach ($rules as $field => $spec) {
            $value = $data[$field] ?? null;
            if (is_string($value)) $value = trim($value);
            $rulesList = explode('|', $spec);
            $required = in_array('required', $rulesList, true);
            if ($value === null || $value === '') {
                if ($required) $errors[$field] = 'This field is required.';
                elseif (array_key_exists($field, $data)) $out[$field] = null;
                continue;
            }
            foreach ($rulesList as $rule) {
                [$name, $arg] = array_pad(explode(':', $rule, 2), 2, null);
                $msg = match ($name) {
                    'max' => mb_strlen((string) $value) > (int) $arg ? "Must be at most $arg characters." : null,
                    'min' => mb_strlen((string) $value) < (int) $arg ? "Must be at least $arg characters." : null,
                    'int' => filter_var($value, FILTER_VALIDATE_INT) === false ? 'Must be a whole number.' : null,
                    'num' => !is_numeric($value) ? 'Must be a number.' : null,
                    'email' => !filter_var($value, FILTER_VALIDATE_EMAIL) ? 'Enter a valid email address.' : null,
                    'phone' => !preg_match('/^\+?[0-9\- ]{10,15}$/', (string) $value) ? 'Enter a valid phone number.' : null,
                    'datetime' => strtotime((string) $value) === false ? 'Enter a valid date/time.' : null,
                    'in' => !in_array((string) $value, explode(',', (string) $arg), true) ? 'Invalid value.' : null,
                    'bool', 'required', 'array' => null,
                    default => null,
                };
                if ($name === 'array' && !is_array($value)) $msg = 'Must be a list.';
                if ($msg) { $errors[$field] = $msg; break; }
            }
            if (!isset($errors[$field])) {
                $out[$field] = match (true) {
                    in_array('int', $rulesList, true) => (int) $value,
                    in_array('num', $rulesList, true) => (float) $value,
                    in_array('bool', $rulesList, true) => filter_var($value, FILTER_VALIDATE_BOOLEAN) ? 1 : 0,
                    in_array('datetime', $rulesList, true) => date('Y-m-d H:i:s', strtotime((string) $value)),
                    default => $value,
                };
            }
        }
        if ($errors) throw HttpError::validation($errors);
        return $out;
    }

    public static function normalizePhone(string $phone): string
    {
        $d = preg_replace('/\D+/', '', $phone);
        if (str_starts_with($d, '03') && strlen($d) === 11) $d = '92' . substr($d, 1); // PK local → intl
        return '+' . $d;
    }
}
