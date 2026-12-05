<?php
header("Access-Control-Allow-Origin: *");
header("Access-Control-Allow-Methods: POST, OPTIONS");
header("Access-Control-Allow-Headers: Content-Type");
header("Content-Type: application/json; charset=utf-8");

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(204);
    exit(0);
}

if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    http_response_code(405);
    echo json_encode(["ok" => false, "error" => "Method not allowed"]);
    exit(0);
}

if (!isset($_FILES['file']) || $_FILES['file']['error'] !== UPLOAD_ERR_OK) {
    http_response_code(400);
    $errCode = isset($_FILES['file']) ? $_FILES['file']['error'] : -1;
    echo json_encode(["ok" => false, "error" => "Missing or invalid file upload (code=" . $errCode . ")"]);
    exit(0);
}

$rawFolder = isset($_POST['folder']) ? trim($_POST['folder']) : '';
$rawName = isset($_POST['filename']) ? trim($_POST['filename']) : basename($_FILES['file']['name']);

$folder = preg_replace('/[^a-zA-Z0-9._-]/', '_', $rawFolder);
$filename = preg_replace('/[^a-zA-Z0-9._-]/', '_', $rawName);

if ($folder === '' || strpos($folder, '..') !== false) {
    http_response_code(400);
    echo json_encode(["ok" => false, "error" => "Invalid folder"]);
    exit(0);
}

if ($filename === '' || strpos($filename, '..') !== false || !preg_match('/\.(jpg|jpeg|png|webp|glb)$/i', $filename)) {
    http_response_code(400);
    echo json_encode(["ok" => false, "error" => "Invalid filename"]);
    exit(0);
}

$baseDir = __DIR__ . '/TechPackImg';
$targetDir = $baseDir . '/' . $folder;
if (!is_dir($targetDir)) {
    if (!@mkdir($targetDir, 0777, true) && !is_dir($targetDir)) {
        http_response_code(500);
        echo json_encode(["ok" => false, "error" => "Cannot create target directory"]);
        exit(0);
    }
}

$targetPath = $targetDir . '/' . $filename;
if (@move_uploaded_file($_FILES['file']['tmp_name'], $targetPath)) {
    http_response_code(200);
    echo json_encode([
        "ok" => true,
        "path" => "/TechPackImg/" . $folder . "/" . $filename
    ]);
} else {
    http_response_code(500);
    echo json_encode(["ok" => false, "error" => "Failed to save uploaded image"]);
}
?>
