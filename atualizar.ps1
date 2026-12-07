# Atualiza os times do Brasfoot com os elencos atuais da ESPN.
# Gera C:\Brasfoot22-23\teams_atualizado (a pasta teams original não é alterada)
# e o relatório relatorio.txt nesta pasta.

$ErrorActionPreference = 'Stop'
$aqui = $PSScriptRoot
$jogo = Split-Path (Split-Path $aqui)
$classpath = (Join-Path $aqui 'java\classes') + ';' + (Join-Path (Split-Path $aqui) 'original.jar')

Write-Host '1/2 Baixando times e elencos da ESPN...'
& python -I (Join-Path $aqui 'coletar.py')
if ($LASTEXITCODE -ne 0) { throw 'Falha na coleta.' }

Write-Host '2/2 Gerando a pasta teams_atualizado...'
# Base: a pasta original. Se "teams" já é uma pasta gerada (você trocou as pastas
# para jogar), a original está em "teams_original".
$base = 'teams'
if ((Test-Path (Join-Path $jogo 'teams\.gerado_pelo_atualizador')) -and (Test-Path (Join-Path $jogo 'teams_original'))) {
    $base = 'teams_original'
}
Write-Host "   base: $base"
Push-Location $jogo
try {
    & java -Xmx2g -cp $classpath Atualizar (Join-Path $aqui 'dados_coletados.json') $base teams_atualizado `
        (Join-Path $aqui 'relatorio.txt') (Join-Path $aqui 'correspondencias.tsv')
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao gerar os times.' }
} finally {
    Pop-Location
}
Write-Host 'Pronto. Confira o relatorio.txt antes de usar a pasta nova.'
