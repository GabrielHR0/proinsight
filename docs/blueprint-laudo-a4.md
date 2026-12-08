# Blueprint Arquitetural: Laudo de Avaliação Física A4 (Print & PDF)
**Sistema:** ProInsight — Plataforma de Avaliação Física e Prescrição Esportiva  
**Versão do Documento:** 1.0.0  
**Data:** 2026-11-20  
**Autor:** Arquiteto de Design e Experiência do ProInsight  
**Status:** Aprovado para Implementação Frontend / Engine de PDF  

---

## 1. Visão Geral & Filosofia de Design (Clean Athletic)

Este blueprint define a arquitetura estrutural, visual e técnica para a geração de **Laudos de Avaliação Física em Formato A4 (210mm x 297mm)**, otimizados para impressão em alta fidelidade e exportação em PDF vetorial.

### 1.1 Alinhamento com a Identidade ProInsight (DESIGN-REFERENCE.md)
O laudo é o artefato tangível mais valioso entregue ao aluno. Ele sintetiza a competência do Profissional de Educação Física (CREF) e a tecnologia do ProInsight. Ele deve respeitar estritamente o manifesto **Anti-AI & Clean Athletic**:

- **Tipografia como Herói:** Os números falam por si. Valores principais são renderizados em pesos pesados (`font-black`, `tracking-tight`), acompanhados de labels em caixa alta com tracking aberto (`tracking-[0.12em] text-[8pt] font-semibold text-muted-foreground`).
- **Zero "AI Look":** É terminantemente proibido o uso de ícones flutuando dentro de círculos/retângulos coloridos translúcidos (`bg-primary/10 text-primary rounded-xl`) para preencher espaço. Nenhum gradiente genérico, nenhuma sombra colorida (`shadow-primary/20`).
- **Seções Abertas (Editorial):** Em vez de empilhar "cards" fechados com bordas grossas e sombras, a página A4 utiliza espaço em branco, linhas finas divisórias (`border-b border-neutral-200`) e hierarquia tipográfica pura.
- **Bicromia Funcional / Alto Contraste:** Otimizado para impressoras monocromáticas e coloridas (laser e jato de tinta). O verde característico do ProInsight (`#00D09E` / Forest Green `#052224`) atua como acento de marca e zona de excelência, enquanto pretos técnicos (`#0F172A`) e cinzas neutros (`#64748B`, `#E2E8F0`) garantem legibilidade sem borrões.

### 1.2 O Desafio Cognitivo: Rigor Científico vs. Compreensão do Aluno Leigo
O laudo atende a dois públicos com necessidades opostas:
1. **O Profissional de Educação Física / Médico / Nutricionista:** Exige dados brutos, método/protocolo documentado (ex: Pollock 7 dobras, Jackson & Pollock 3 dobras, Faulkner, Rockport, Cooper, InBody tetrapolar), equações empregadas, somatório de dobras ($\Sigma$) e precisão decimal.
2. **O Aluno / Avaliado:** Quer respostas imediatas e intuitivas: *"Como estou?", "Estou acima da gordura ideal?", "Ganhei massa muscular?", "Qual é o meu risco de saúde?"*.

A solução é o **Design em Duas Camadas de Leitura (Dual-Layer Scanning)**:
- **Camada Macro (Scan Rápido em 5 segundos):** Seção Hero com % de Gordura, Massa Magra, IMC e uma **Régua Visual Contínua de Faixas** (onde o marcador visual mostra instantaneamente se o aluno está no verde, médio ou zona de atenção).
- **Camada Micro (Rigor Clínico):** Tabelas detalhadas de perímetros, dobras, somatórios e fórmulas no modelo editorial de listagem com linhas de divisão sutis.

---

## 2. Dimensões Físicas, Margens e Engenharia de Impressão A4

A impressão via browser (`@media print`) e engines de PDF headless (Puppeteer, Playwright, Chromium PDF) sofrem frequentemente de quebras de página indesejadas (1 página transbordando 2 linhas para uma 2ª página em branco). Para eliminar essa falha, aplicamos parâmetros físicos milimétricos rígidos.

### 2.1 Especificações Métricas A4

| Parâmetro | Medida Física | Justificativa Técnica |
|---|---|---|
| **Formato** | A4 Portrait (Retrato) | 210mm de largura x 297mm de altura padrão ISO 216. |
| **Margens Seguras** | `12mm` topo/rodapé, `14mm` laterais | Deixa `182mm` de largura útil e `273mm` de altura útil. Margem suficiente para prender em prancheta ou grampeador sem cortar conteúdo. |
| **DPI de Renderização** | `300 DPI` (ou vetor 100%) | Todo texto em tipografia vetorial nativa e gráficos em SVG puro inline. Zero imagens bitmap rasterizadas (exceto logo do tenant em alta resolução). |
| **Estratégia de Páginas** | **Modelo 1:** Laudo Resumo 1 Página<br>**Modelo 2:** Laudo Completo 2 Páginas | **Pág 1:** Identificação, Hero, Composição Corporal, Antropometria & Silhueta.<br>**Pág 2:** Desempenho Cardiorrespiratório (VO2), Zonas FC, Testes Funcionais, Prescrição & Assinatura. |

### 2.2 Regras Estritas de CSS Paged Media
```css
@page {
  size: A4 portrait;
  margin: 12mm 14mm;
}

@media print {
  html, body {
    width: 210mm;
    height: 297mm;
    background: #FFFFFF !important;
    color: #0F172A !important;
    font-family: 'Poppins', -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    -webkit-print-color-adjust: exact !important;
    print-color-adjust: exact !important;
  }

  .page-container {
    width: 182mm;
    min-height: 273mm;
    max-height: 273mm;
    page-break-after: always;
    break-after: page;
    box-sizing: border-box;
    position: relative;
    overflow: hidden;
  }

  /* Evita quebras órfãs dentro de blocos atômicos */
  .no-break {
    break-inside: avoid;
    page-break-inside: avoid;
  }
}
```

---

## 3. Wireframes Estruturais (ASCII & Grid Layout)

### 3.1 Página 1: Identificação, Composição Corporal & Antropometria

```
+-----------------------------------------------------------------------------------+ [182mm]
| [LOGO TENANT]   ACADEMIA IRON PEAK / CT PERFORMANCE             CREF 019284-G/SP   | -> Cabeçalho
| Relatório Técnico de Avaliação Física • Protocolo: Pollock 7 Dobras                |    Tenant &
|-----------------------------------------------------------------------------------|    Avaliador
| ALUNO: Rodrigo Mendes de Souza       | IDADE: 28 anos   | SEXO: Masculino          | -> Faixa de
| ALTURA: 182.0 cm | PESO: 81.4 kg     | DATA: 20/11/2026 | OBJETIVO: Hipertrofia   |    Identificação
|===================================================================================|
| HERO METRICS (DADOS PRINCIPAIS DE IMPACTO)                                        |
|                                                                                   |
|    GORDURA CORPORAL          MASSA MAGRA            MASSA GORDA            IMC    | -> Seção Hero
|       14.2 %                  69.8 kg                11.6 kg            24.6      |    (Tipografia
|    [ BOM / ATLETA ]        [ 85.8% Total ]        [ 14.2% Total ]    [ EUTRÓFICO ]|    como Herói)
|-----------------------------------------------------------------------------------|
| RÉGUA VISUAL DE PERCENTUAL DE GORDURA (CLASSIFICAÇÃO POLLOCK/ACSM - MASCULINO 20-29) |
|   Atleta (<10%) | Excelente (10-14%) | Bom (15-19%) | Médio (20-24%) | Risco (>25%)|
|  [============|========▼==========|=============|=============|=============]     | -> Segmented
|                         14.2% (Excelente/Bom)                                     |    Range Bar
|===================================================================================|
| ANTROPOMETRIA & MAPEAMENTO MORFOLÓGICO                                            |
|                                                                                   |
|  +-- PERÍMETROS (cm) --------+  +-- SILHUETA SVG --+  +-- DOBRAS CUTÂNEAS (mm) -+ |
|  | Tórax:              99.5  |  |      / \         |  | Subescapular:     12.0  | |
|  | Braço Rel. (D/E): 36/35.8 |  |     ( . ) Tórax  |  | Tricipital:        9.5  | |
|  | Braço Con. (D/E): 38.5/38 |  |     / | \        |  | Peitoral:          8.0  | |
|  | Cintura:            78.0  |  |    |  |  | Cintu |  | Axilar Média:     11.0  | |
|  | Abdômen:            83.5  |  |     \ | /        |  | Supra-ilíaca:     13.5  | |
|  | Quadril:            98.0  |  |      | |  Abdome |  | Abdominal:       16.0  | |
|  | Coxa Medial:  56.5 / 56.0 |  |      / \         |  | Coxa:             12.0  | |
|  | Panturrilha:  38.0 / 38.0 |  |     /   \ Coxa   |  |------------------------| |
|  | Relação C/Q (RCQ):   0.80 |  |    |     |       |  | SOMATÓRIO (Σ7): 82.0 mm | |
|  | Risco RCQ:       BAIXO    |  |    |     | Panto |  | Densidade:   1.066 g/cm3| |
|  +---------------------------+  +------------------+  +-------------------------+ |
|-----------------------------------------------------------------------------------|
| EVOLUÇÃO COMPARATIVA (ÚLTIMAS 3 AVALIAÇÕES)                                       |
|  Data        | Peso    | % Gordura | Massa Magra | Massa Gorda | Cintura | RCQ    | -> Linhas de
|  20/05/2026  | 85.0 kg | 18.5 %    | 69.2 kg     | 15.8 kg     | 83.0 cm | 0.83   |    Tabela com
|  20/08/2026  | 83.0 kg | 16.1 %    | 69.6 kg     | 13.4 kg     | 80.5 cm | 0.81   |    divisão sutil
|  20/11/2026  | 81.4 kg | 14.2 %    | 69.8 kg     | 11.6 kg     | 78.0 cm | 0.80   |
|-----------------------------------------------------------------------------------|
| ProInsight Medical & Athletic Suite • Página 1 de 2             Hash: 8f4c2e1b-90a1|
+-----------------------------------------------------------------------------------+
```

---

### 3.2 Página 2: Aptidão Cardiorrespiratória, Prescrição & Rodapé Legal

```
+-----------------------------------------------------------------------------------+ [182mm]
| [LOGO TENANT]   ACADEMIA IRON PEAK / CT PERFORMANCE             CREF 019284-G/SP   |
| Relatório Técnico de Avaliação Física • Desempenho Cardiorrespiratório & Prescrição|
|-----------------------------------------------------------------------------------|
| ALUNO: Rodrigo Mendes de Souza       | IDADE: 28 anos   | AVALIADOR: Prof. Marcos Silva|
|===================================================================================|
| CAPACIDADE CARDIORRESPIRATÓRIA (VO2 MÁXIMO)                                       |
|                                                                                   |
|   VO2 MÁXIMO ESTIMADO         TESTE UTILIZADO             CLASSIFICAÇÃO ACSM      | -> Cardiorresp.
|    48.5 mL/kg/min             Cooper 12 Minutos (Pista)      EXCELENTE            |    Hero
|   [ Distância: 2.850 m ]      [ FC Final: 174 bpm ]       [ Percentil: P85 ]      |
|                                                                                   |
|  RÉGUA NORMATIVA VO2 MÁX (ACSM 11ª ED. / COOPER INSTITUTE - HOMENS 20-29 ANOS)    |
|   Muito Ruim (<33) | Ruim (33-36) | Médio (37-41) | Bom (42-45) | Excelente (≥46) |
|  [================|==============|==============|=============|========▼======]   |
|                                                                 48.5 mL/kg/min    |
|-----------------------------------------------------------------------------------|
| ZONAS DE TREINAMENTO CARDÍACO ALVO (FCM Estimada Tanaka: 188 bpm | FC Repouso: 58)|
|  Zona 1 (Recuperação Ativa / Regenerativo):    110 - 125 bpm  (50 - 60%)          |
|  Zona 2 (Capacidade Aeróbica / Lipolítica):    126 - 142 bpm  (60 - 70%)  <-- ALVO|
|  Zona 3 (Resistência Cardiorrespiratória):     143 - 159 bpm  (70 - 80%)          |
|  Zona 4 (Limiar Anaeróbico / Tempo Run):       160 - 173 bpm  (80 - 90%)          |
|  Zona 5 (Potência Aeróbica Máxima / HIIT):     174 - 188 bpm  (90 - 100%)         |
|===================================================================================|
| PARECER TÉCNICO & METAS DE PRESCRIÇÃO (EDITORIAL OPEN SPACE)                      |
|                                                                                   |
| "Excelente evolução nos últimos 90 dias, com perda de 4.2 kg de massa adiposa e   |
| manutenção integral da massa magra. A relação cintura-quadril recuou para nível   |
| de baixíssimo risco coronariano. O VO2max atingiu patamar de atleta amador.       |
|                                                                                   |
| DIRETRIZES PARA O PRÓXIMO MICROCICLO:                                             |
| 1. Foco em hipertrofia tensional nos membros inferiores (perímetros de coxa).     |
| 2. Manutenção do treinamento de endurance em Zona 2 (2x semana, 40 min).          |
| 3. Inclusão de 1 sessão semanal de estímulo intervalado (HIIT Z4/Z5).             |
|                                                                                   |
| METAS PARA REAVALIAÇÃO EM 90 DIAS (20/02/2027):                                   |
| [ ] Atingir 13.0% de gordura corporal (-1.0 kg de gordura)                        |
| [ ] Ganho de 1.2 kg de massa muscular                                             |
| [ ] Atingir 3.000m no teste de Cooper 12 min"                                     |
|===================================================================================|
| VALIDAÇÃO TÉCNICA E RESPONSABILIDADE PROFISSIONAL                                 |
|                                                                                   |
|   _______________________________________          [ QR CODE DE VALIDAÇÃO ]       | -> Assinatura,
|   PROF. MARCOS AURELIO DA SILVA                    Verifique a autenticidade      |    CREF &
|   Profissional de Educação Física - Avaliador      deste laudo digital no app     |    QR Code
|   CREF 019284-G/SP                                 proinsight.com.br/v/8f4c2e1b   |
|                                                                                   |
| Laudo emitido em conformidade com as diretrizes do CONFEF/CREF. Válido por 90 dias.|
+-----------------------------------------------------------------------------------+
```

---

## 4. Componentes Anatômicos Detalhados

### 4.1 Cabeçalho Institucional (Tenant Branding)
- **Logotipo do Tenant:** Alinhado à esquerda, altura máxima de `14mm` (proporção preservada). Em alta densidade (SVG ou PNG 600dpi).
- **Dados da Organização:** Razão social, nome fantasia, CNPJ, telefone/WhatsApp e e-mail de suporte.
- **Identificação do Protocolo:** Nome formal do protocolo científico aplicado (ex: *Jackson & Pollock 7 Dobras / Siri*, *Bioimpedância Multifrequencial BIA*, *Cooper 12 min*, *ACSM Aerobic Guidelines*).
- **Código de Identificação Único do Laudo:** UUID ou chave curta alfanumérica para rastreabilidade de auditoria.

### 4.2 Bloco de Dados do Avaliado (Aluno)
Grid editorial compacto em 4 colunas com micro-labels superiores:
1. **Nome Completo:** Tipografia bold `11pt`.
2. **Idade / Data de Nascimento:** `28 anos (14/03/1998)`.
3. **Sexo Biológico:** Fundamental para a parametrização das fórmulas metabólicas.
4. **Estatura e Massa Corporal:** Valores com unidade tipográfica editorial (`182.0 cm`, `81.4 kg`).
5. **Data da Coleta / Avaliador Responsável.**

### 4.3 Seção Hero: Métricas Vitais de Composição Corporal
Seguindo o princípio **"Tipografia como Herói"**:
- Os valores numéricos são exibidos em `26pt` a `32pt` `font-black`, com a unidade (ex: `%`, `kg`) em `14pt` `font-bold text-neutral-500` adjacente.
- Abaixo do número, uma badge sutil em tipografia de contraste (ex: `BOM / PERCENTIL P75`), sem cores de fundo gritantes que mancham na impressão.
- As quatro métricas fundamentais da seção Hero:
  1. **Percentual de Gordura Corporal (%):** A métrica rainha da avaliação física.
  2. **Massa Livre de Gordura / Massa Magra (kg):** Quantidade absoluta e percentual da massa isenta de gordura.
  3. **Massa Adiposa / Massa Gorda (kg):** Quantidade absoluta de tecido adiposo estocado.
  4. **Índice de Massa Corporal - IMC (kg/m²):** Padrão OMS com classificação de corte.

### 4.4 Réguas Gráficas de Faixas (Segmented Range Bars)
Para resolver a dificuldade do aluno leigo em interpretar tabelas com 5 colunas e múltiplos intervalos de idade, desenvolvemos a **Régua Segmentada Linear**:
- **Estrutura:** Uma barra horizontal contínua dividida visualmente nas faixas normativas da população do avaliado (com base na idade e sexo):
  - *Essencial/Atleta* | *Excelente* | *Bom* | *Médio/Aceitável* | *Abaixo da Média* | *Risco/Elevado*
- **Indicador (Pointer/Needle):** Um marcador triangular ou linha de prumo vertical (`▼`) posicionado matematicamente em percentagem sobre a régua, indicando o valor exato do aluno.
- **Paleta de Cores para Impressão:**
  - *Excelente / Atleta:* Verde Esmeralda `#00D09E` / `#059669`
  - *Bom / Média Adequada:* Verde Sálvia `#34D399` / `#10B981`
  - *Médio / Limítrofe:* Âmbar Suave `#F59E0B`
  - *Atenção / Risco:* Coral Esportivo `#EF4444` / `#DC2626`
- **Tolerância Monocromática:** A régua possui contornos finos de `0.5pt` entre cada segmento para que, mesmo impressa em preto e branco (escala de cinza), as divisões permaneçam nítidas.

### 4.5 Mapeamento Morfológico: Dobras Cutâneas & Perímetros
Apresentação em 3 colunas coordenadas:
1. **Perímetros Corporais (Circunferências):** Tabela editorial listando todas as circunferências em centímetros, com indicação de lateralidade (Direita vs. Esquerda) para detecção de assimetrias musculares. Cálculo automático da Relação Cintura-Quadril (RCQ) e Relação Cintura-Estatura (RCE).
2. **Silhueta Anatômica Vetorial (SVG):** Representação minimalista da figura humana (vista frontal e dorsal) com pontos âncora indicando a localização exata das dobras e perímetros aferidos.
3. **Dobras Cutâneas (Skinfolds):** Tabela detalhada das dobras aferidas com plicômetro milimétrico (Peitoral, Axilar Média, Subescapular, Tricipital, Supra-ilíaca, Abdominal, Coxa, Panturrilha Medial). Linha de destaque para o Somatório ($\Sigma$) e a Densidade Corporal resultante ($g/cm^3$).

### 4.6 Módulo Cardiorrespiratório & Zonas de Frequência Cardíaca
- **VO2 Máximo Estimado:** Valor em destaque (`mL/kg/min`) com referência ao teste realizado (Cooper 12 min, Teste de Caminhada de 1 Milha Rockport, Teste de Rampa em Esteira).
- **Classificação Normativa do ACSM / Cooper Institute:** Categorização etária e por gênero em régua visual idêntica à de composição corporal.
- **Tabela de Zonas de Frequência Cardíaca (FCM / Karvonen):**
  - Definição clara das 5 zonas de treinamento com faixas exatas de bpm calculadas para o indivíduo.
  - Sinalização da zona prioritária para o objetivo do aluno (ex: *Zona 2 - Endurance Lipolítico* para queima de gordura e capacidade oxidativa mitocondrial).

### 4.7 Espaço Editorial: Parecer Clínico & Prescrição
- O diferencial humano do personal trainer ou avaliador: um espaço de escrita com tipografia editorial arejada, diagramado com linhas pautadas discretas (`border-b border-dashed border-neutral-200`) ou bloco tipográfico justificado.
- Subdivisões estruturadas:
  - *Diagnóstico e Evolução Funcional*
  - *Diretrizes de Treinamento e Intensidade*
  - *Metas Contratuais para a Próxima Reavaliação*

### 4.8 Rodapé de Validação Técnica e Legal
- **Assinatura e CREF:** Linha formal para assinatura manual ou assinatura digital com carimbo de horário.
- **Registro Profissional:** Exibição obrigatória do CREF ativo com o respectivo Conselho Regional de classe.
- **QR Code de Autenticidade Digital:** Permite ao aluno, médico ou nutricionista escanear o papel com o smartphone e acessar a versão interativa online, gráficos dinâmicos e histórico na nuvem do ProInsight.
- **Hash SHA-256 Curto:** Impresso em fonte monospace para verificação de integridade contra fraudes em academias e clínicas.

---

## 5. Especificações Técnicas de CSS & Engine de Impressão

Abaixo está o arquivo CSS de referência completo para a engine de impressão do ProInsight (`print-laudo.css`), totalmente compatível com Tailwind CSS, `@media print` e geração via Chromium headless / Puppeteer.

```css
/* ==========================================================================
   PROINSIGHT A4 PRINT ENGINE (print-laudo.css)
   Padrão: Clean Athletic • Paged Media ISO 216 A4 (210mm x 297mm)
   ========================================================================== */

@import url('https://fonts.googleapis.com/css2?family=Poppins:wght@300;400;500;600;700;800;900&display=swap');

:root {
  --color-primary: #00D09E;
  --color-primary-dark: #052224;
  --color-neutral-900: #0F172A;
  --color-neutral-700: #334155;
  --color-neutral-500: #64748B;
  --color-neutral-300: #CBD5E1;
  --color-neutral-100: #F1F5F9;
  --color-neutral-50:  #F8FAFC;
  --color-status-excel: #059669;
  --color-status-good:  #10B981;
  --color-status-avg:   #F59E0B;
  --color-status-risk:  #DC2626;
}

@page {
  size: A4 portrait;
  margin: 12mm 14mm;
}

* {
  box-sizing: border-box;
  -webkit-font-smoothing: antialiased;
  -moz-osx-font-smoothing: grayscale;
}

body {
  margin: 0;
  padding: 0;
  background-color: #FFFFFF;
  color: var(--color-neutral-900);
  font-family: 'Poppins', -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
  font-size: 9pt;
  line-height: 1.35;
}

/* Container de Página Rígido A4 */
.sheet-a4 {
  width: 182mm;
  height: 273mm;
  max-height: 273mm;
  overflow: hidden;
  position: relative;
  page-break-after: always;
  break-after: page;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

/* Otimização de Impressão */
@media print {
  body {
    -webkit-print-color-adjust: exact !important;
    print-color-adjust: exact !important;
  }

  .sheet-a4 {
    margin: 0 !important;
    padding: 0 !important;
    box-shadow: none !important;
    border: none !important;
  }
}

/* Preview em tela (Modo Desenvolvedor / Desktop) */
@media screen {
  body {
    background-color: #E2E8F0;
    padding: 20px;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 30px;
  }

  .sheet-a4 {
    background-color: #FFFFFF;
    box-shadow: 0 10px 25px -5px rgba(0, 0, 0, 0.1), 0 8px 10px -6px rgba(0, 0, 0, 0.1);
    padding: 12mm 14mm;
    width: 210mm;
    height: 297mm;
  }
}

/* Tipografia Editorial Hero */
.hero-value {
  font-size: 26pt;
  font-weight: 900;
  letter-spacing: -0.04em;
  line-height: 1;
  color: var(--color-neutral-900);
}

.hero-unit {
  font-size: 11pt;
  font-weight: 700;
  color: var(--color-neutral-500);
  margin-left: 2px;
}

.label-caps {
  font-size: 7pt;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.12em;
  color: var(--color-neutral-500);
}

/* Réguas Gráficas de Faixas */
.range-bar-container {
  width: 100%;
  position: relative;
  margin-top: 6px;
  margin-bottom: 8px;
}

.range-bar-track {
  display: flex;
  width: 100%;
  height: 8px;
  border-radius: 9999px;
  overflow: hidden;
  border: 0.5pt solid var(--color-neutral-300);
}

.range-segment {
  height: 100%;
}

.range-segment.excel { background-color: var(--color-status-excel); }
.range-segment.good  { background-color: var(--color-status-good); }
.range-segment.avg   { background-color: var(--color-status-avg); }
.range-segment.risk  { background-color: var(--color-status-risk); }

.range-pointer {
  position: absolute;
  top: -4px;
  transform: translateX(-50%);
  display: flex;
  flex-direction: column;
  align-items: center;
}

.range-pointer-pin {
  width: 0;
  height: 0;
  border-left: 4px solid transparent;
  border-right: 4px solid transparent;
  border-top: 6px solid var(--color-neutral-900);
}

.range-pointer-label {
  font-size: 6.5pt;
  font-weight: 800;
  color: var(--color-neutral-900);
  margin-top: 10px;
  white-space: nowrap;
}

/* Tabelas Editoriais */
.table-editorial {
  width: 100%;
  border-collapse: collapse;
  font-size: 8pt;
}

.table-editorial th {
  text-align: left;
  font-size: 6.5pt;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.1em;
  color: var(--color-neutral-500);
  border-bottom: 1.5pt solid var(--color-neutral-900);
  padding: 3px 4px;
}

.table-editorial td {
  padding: 3.5px 4px;
  border-bottom: 0.5pt solid var(--color-neutral-100);
  color: var(--color-neutral-900);
}

.table-editorial tr:last-child td {
  border-bottom: 1pt solid var(--color-neutral-300);
}

/* Seções de Borda Sutil */
.section-divider {
  border-top: 1pt solid var(--color-neutral-200);
  margin: 8px 0;
}
```

---

## 6. Template HTML Semântico de Exemplo (Página 1 do Laudo)

O código HTML semântico abaixo pode ser utilizado diretamente no frontend React/Next.js ou injetado em um microserviço gerador de PDF:

```html
<!DOCTYPE html>
<html lang="pt-BR">
<head>
  <meta charset="UTF-8">
  <title>Laudo de Avaliação Física - ProInsight</title>
  <link rel="stylesheet" href="print-laudo.css">
  <style>
    /* Estilos inline para o grid modular da página 1 */
    .header-grid {
      display: grid;
      grid-template-columns: 1fr auto;
      align-items: center;
      border-bottom: 2pt solid #0F172A;
      padding-bottom: 6px;
    }
    .student-grid {
      display: grid;
      grid-template-columns: 2fr 1fr 1fr 1fr 1fr;
      gap: 8px;
      background-color: #F8FAFC;
      border: 0.5pt solid #E2E8F0;
      border-radius: 6px;
      padding: 6px 10px;
      margin-top: 6px;
      margin-bottom: 10px;
    }
    .hero-strip {
      display: grid;
      grid-template-columns: repeat(4, 1fr);
      gap: 12px;
      border-bottom: 1pt solid #E2E8F0;
      padding-bottom: 8px;
    }
    .morph-grid {
      display: grid;
      grid-template-columns: 1fr 130px 1fr;
      gap: 12px;
      margin-top: 8px;
      align-items: start;
    }
    .history-section {
      margin-top: 10px;
      border-top: 1pt solid #E2E8F0;
      padding-top: 6px;
    }
    .footer-stamp {
      display: flex;
      justify-content: space-between;
      align-items: center;
      border-top: 0.5pt solid #CBD5E1;
      padding-top: 6px;
      font-size: 7pt;
      color: #64748B;
    }
  </style>
</head>
<body>

  <!-- PÁGINA 1: COMPOSIÇÃO CORPORAL & ANTROPOMETRIA -->
  <div class="sheet-a4">
    
    <!-- TOPO: HEADER DO TENANT & IDENTIFICAÇÃO -->
    <div>
      <header class="header-grid">
        <div>
          <div style="font-size: 13pt; font-weight: 900; letter-spacing: -0.02em; color: #0F172A;">
            CENTRO DE TREINAMENTO PERFORMANCE
          </div>
          <div style="font-size: 7.5pt; color: #64748B; font-weight: 500;">
            Av. Paulista, 1000 - São Paulo, SP • (11) 98765-4321 • contato@ctperformance.com.br
          </div>
        </div>
        <div style="text-align: right;">
          <div style="display: inline-block; background-color: #052224; color: #00D09E; font-size: 7pt; font-weight: 800; padding: 2px 8px; border-radius: 4px; letter-spacing: 0.08em;">
            PROINSIGHT ATHLETIC
          </div>
          <div style="font-size: 7pt; color: #64748B; margin-top: 2px;">
            Protocolo: <strong>Pollock 7 Dobras / Siri</strong>
          </div>
        </div>
      </header>

      <!-- DADOS DO ALUNO -->
      <section class="student-grid">
        <div>
          <div class="label-caps">Aluno / Avaliado</div>
          <div style="font-weight: 800; font-size: 9.5pt; color: #0F172A;">Rodrigo Mendes de Souza</div>
        </div>
        <div>
          <div class="label-caps">Idade / Sexo</div>
          <div style="font-weight: 700; font-size: 8.5pt;">28 anos • Masc.</div>
        </div>
        <div>
          <div class="label-caps">Estatura</div>
          <div style="font-weight: 700; font-size: 8.5pt;">182.0 cm</div>
        </div>
        <div>
          <div class="label-caps">Massa Atual</div>
          <div style="font-weight: 700; font-size: 8.5pt;">81.4 kg</div>
        </div>
        <div>
          <div class="label-caps">Data Avaliação</div>
          <div style="font-weight: 700; font-size: 8.5pt;">20/11/2026</div>
        </div>
      </section>

      <!-- SEÇÃO HERO: METRIC CLUSTERS -->
      <section class="hero-strip">
        <div>
          <div class="label-caps">Gordura Corporal</div>
          <div style="display: flex; align-items: baseline;">
            <span class="hero-value" style="color: #059669;">14.2</span>
            <span class="hero-unit">%</span>
          </div>
          <div style="font-size: 7pt; font-weight: 700; color: #059669; text-transform: uppercase;">
            Excelente / Atleta
          </div>
        </div>
        <div>
          <div class="label-caps">Massa Livre de Gordura</div>
          <div style="display: flex; align-items: baseline;">
            <span class="hero-value">69.8</span>
            <span class="hero-unit">kg</span>
          </div>
          <div style="font-size: 7pt; color: #64748B; font-weight: 600;">
            85.8% do peso corporal
          </div>
        </div>
        <div>
          <div class="label-caps">Massa Gorda (Adiposa)</div>
          <div style="display: flex; align-items: baseline;">
            <span class="hero-value">11.6</span>
            <span class="hero-unit">kg</span>
          </div>
          <div style="font-size: 7pt; color: #64748B; font-weight: 600;">
            14.2% do peso corporal
          </div>
        </div>
        <div>
          <div class="label-caps">Índice de Massa Corporal</div>
          <div style="display: flex; align-items: baseline;">
            <span class="hero-value">24.6</span>
            <span class="hero-unit">kg/m²</span>
          </div>
          <div style="font-size: 7pt; font-weight: 700; color: #0F172A; text-transform: uppercase;">
            Eutrófico (Normal)
          </div>
        </div>
      </section>

      <!-- RÉGUA VISUAL DE % DE GORDURA -->
      <section style="margin-top: 8px;">
        <div style="display: flex; justify-content: space-between; align-items: center;">
          <span class="label-caps">Escala Classificatória: Pollock / ACSM (Homens 20-29 anos)</span>
          <span style="font-size: 7pt; font-weight: 700; color: #0F172A;">Marcador: 14.2% (Excelente)</span>
        </div>

        <div class="range-bar-container">
          <div class="range-bar-track">
            <div class="range-segment excel" style="width: 25%;" title="Excelente (<11%)"></div>
            <div class="range-segment good"  style="width: 25%;" title="Bom (11-15%)"></div>
            <div class="range-segment avg"   style="width: 25%;" title="Médio (16-20%)"></div>
            <div class="range-segment risk"  style="width: 25%;" title="Risco (>20%)"></div>
          </div>
          <!-- Ponteiro apontando para 14.2% na faixa Good -->
          <div class="range-pointer" style="left: 42%;">
            <div class="range-pointer-pin"></div>
            <div class="range-pointer-label">14.2%</div>
          </div>
        </div>

        <div style="display: flex; justify-content: space-between; font-size: 6pt; color: #64748B; font-weight: 600; text-transform: uppercase;">
          <span>Atleta (&lt;10%)</span>
          <span>Excelente (10-14%)</span>
          <span>Bom (15-19%)</span>
          <span>Médio (20-24%)</span>
          <span>Risco (&gt;25%)</span>
        </div>
      </section>

      <!-- MAPEAMENTO MORFOLÓGICO (PERÍMETROS + SILHUETA SVG + DOBRAS) -->
      <section class="morph-grid">
        <!-- COLUNA 1: PERÍMETROS -->
        <div>
          <div class="label-caps" style="margin-bottom: 4px;">Perimetria (cm)</div>
          <table class="table-editorial">
            <thead>
              <tr><th>Região</th><th style="text-align: right;">Medida</th></tr>
            </thead>
            <tbody>
              <tr><td>Tórax</td><td style="text-align: right; font-weight: 700;">99.5</td></tr>
              <tr><td>Cintura</td><td style="text-align: right; font-weight: 700;">78.0</td></tr>
              <tr><td>Abdômen</td><td style="text-align: right; font-weight: 700;">83.5</td></tr>
              <tr><td>Quadril</td><td style="text-align: right; font-weight: 700;">98.0</td></tr>
              <tr><td>Braço Dir. (Rel/Con)</td><td style="text-align: right; font-weight: 700;">36.0 / 38.5</td></tr>
              <tr><td>Braço Esq. (Rel/Con)</td><td style="text-align: right; font-weight: 700;">35.8 / 38.0</td></tr>
              <tr><td>Coxa Medial (D/E)</td><td style="text-align: right; font-weight: 700;">56.5 / 56.0</td></tr>
              <tr><td>Panturrilha (D/E)</td><td style="text-align: right; font-weight: 700;">38.0 / 38.0</td></tr>
              <tr>
                <td style="font-weight: 700;">Relação C/Q</td>
                <td style="text-align: right; font-weight: 800; color: #059669;">0.80 (Baixo)</td>
              </tr>
            </tbody>
          </table>
        </div>

        <!-- COLUNA 2: SILHUETA ANATÔMICA VETORIAL SVG -->
        <div style="text-align: center; border: 0.5pt solid #E2E8F0; border-radius: 6px; padding: 4px;">
          <div class="label-caps" style="margin-bottom: 2px;">Mapeamento</div>
          <svg viewBox="0 0 100 180" width="100" height="150" xmlns="http://www.w3.org/2000/svg">
            <!-- Cabeça -->
            <circle cx="50" cy="14" r="8" fill="#CBD5E1" />
            <!-- Tronco e Braços -->
            <path d="M42 24 L28 45 L32 47 L44 32 L44 75 L38 125 L45 125 L48 78 L52 78 L55 125 L62 125 L56 75 L56 32 L68 47 L72 45 L58 24 Z" fill="#E2E8F0" stroke="#94A3B8" stroke-width="0.8" />
            <!-- Pontos de Dobras e Callouts -->
            <circle cx="44" cy="38" r="2.5" fill="#00D09E" stroke="#052224" stroke-width="0.6" /> <!-- Peitoral -->
            <circle cx="50" cy="62" r="2.5" fill="#00D09E" stroke="#052224" stroke-width="0.6" /> <!-- Abdominal -->
            <circle cx="42" cy="58" r="2.5" fill="#00D09E" stroke="#052224" stroke-width="0.6" /> <!-- Supra-ilíaca -->
            <circle cx="45" cy="95" r="2.5" fill="#00D09E" stroke="#052224" stroke-width="0.6" /> <!-- Coxa -->
          </svg>
          <div style="font-size: 6pt; color: #64748B; font-weight: 600;">• Pontos Calibrados</div>
        </div>

        <!-- COLUNA 3: DOBRAS CUTÂNEAS -->
        <div>
          <div class="label-caps" style="margin-bottom: 4px;">Dobras Cutâneas (mm)</div>
          <table class="table-editorial">
            <thead>
              <tr><th>Região Anatômica</th><th style="text-align: right;">Medida</th></tr>
            </thead>
            <tbody>
              <tr><td>Subescapular</td><td style="text-align: right; font-weight: 700;">12.0</td></tr>
              <tr><td>Tricipital</td><td style="text-align: right; font-weight: 700;">9.5</td></tr>
              <tr><td>Peitoral</td><td style="text-align: right; font-weight: 700;">8.0</td></tr>
              <tr><td>Axilar Média</td><td style="text-align: right; font-weight: 700;">11.0</td></tr>
              <tr><td>Supra-ilíaca</td><td style="text-align: right; font-weight: 700;">13.5</td></tr>
              <tr><td>Abdominal</td><td style="text-align: right; font-weight: 700;">16.0</td></tr>
              <tr><td>Coxa</td><td style="text-align: right; font-weight: 700;">12.0</td></tr>
              <tr>
                <td style="font-weight: 700;">Somatório (Σ7)</td>
                <td style="text-align: right; font-weight: 800;">82.0 mm</td>
              </tr>
              <tr>
                <td style="font-weight: 700;">Densidade Corp.</td>
                <td style="text-align: right; font-weight: 800;">1.066 g/cm³</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- HISTÓRICO EVOLUTIVO -->
      <section class="history-section">
        <div class="label-caps" style="margin-bottom: 4px;">Evolução Histórica das Últimas Avaliações</div>
        <table class="table-editorial">
          <thead>
            <tr>
              <th>Data</th>
              <th style="text-align: right;">Massa Total</th>
              <th style="text-align: right;">% Gordura</th>
              <th style="text-align: right;">Massa Magra</th>
              <th style="text-align: right;">Massa Gorda</th>
              <th style="text-align: right;">Cintura</th>
              <th style="text-align: right;">RCQ</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td>20/05/2026</td>
              <td style="text-align: right;">85.0 kg</td>
              <td style="text-align: right;">18.5 %</td>
              <td style="text-align: right;">69.2 kg</td>
              <td style="text-align: right;">15.8 kg</td>
              <td style="text-align: right;">83.0 cm</td>
              <td style="text-align: right;">0.83</td>
            </tr>
            <tr>
              <td>20/08/2026</td>
              <td style="text-align: right;">83.0 kg</td>
              <td style="text-align: right;">16.1 %</td>
              <td style="text-align: right;">69.6 kg</td>
              <td style="text-align: right;">13.4 kg</td>
              <td style="text-align: right;">80.5 cm</td>
              <td style="text-align: right;">0.81</td>
            </tr>
            <tr style="background-color: #F8FAFC;">
              <td style="font-weight: 700;">20/11/2026 (Atual)</td>
              <td style="text-align: right; font-weight: 700;">81.4 kg</td>
              <td style="text-align: right; font-weight: 800; color: #059669;">14.2 %</td>
              <td style="text-align: right; font-weight: 700;">69.8 kg</td>
              <td style="text-align: right; font-weight: 700;">11.6 kg</td>
              <td style="text-align: right; font-weight: 700;">78.0 cm</td>
              <td style="text-align: right; font-weight: 700;">0.80</td>
            </tr>
          </tbody>
        </table>
      </section>
    </div>

    <!-- RODAPÉ DA PÁGINA 1 -->
    <footer class="footer-stamp">
      <div>Avaliador: Prof. Marcos Aurélio da Silva • CREF 019284-G/SP</div>
      <div>Autenticidade: <strong>proinsight.com.br/v/8f4c2e1b</strong> • Pág. 1 de 2</div>
    </footer>

  </div>

</body>
</html>
```

---

## 7. Catálogo de Assets Visuais & Vetores SVG

Para garantir nitidez absoluta na impressão (300 DPI) e manter o arquivo leve sem dependências externas de imagens rasterizadas, o ProInsight utiliza os seguintes assets em SVG inline ou componentes reutilizáveis.

### 7.1 Silhuetas Anatômicas Vetoriais (Frente e Costas)
- **Especificações:**
  - `viewBox="0 0 160 280"`
  - Traçado limpo (`stroke="#94A3B8" stroke-width="1"`), preenchimento neutro sutil (`fill="#F1F5F9"`).
  - Variantes: **Feminina** (maior ênfase na relação cintura-quadril) e **Masculina** (ombros e tórax mais largos).
  - Marcadores de Plicômetro: Círculos vetoriais (`<circle r="3" fill="#00D09E" stroke="#052224" />`) com coordenadas exatas para:
    - *Frente:* Peitoral, Axilar Média, Abdominal, Supra-ilíaca, Coxa Medial.
    - *Costas:* Subescapular, Tricipital, Panturrilha Medial.

### 7.2 Régua Segmentada de Classificação (Stepped Range Bar Component)
Componente React / SVG que recebe dinamicamente as faixas do protocolo (ex: Pollock, ACSM, OMS) e a pontuação do aluno:
- **Cálculo da Posição do Ponteiro:**
  $$X\% = \frac{\text{ValorAluno} - \text{MínimoEscala}}{\text{MáximoEscala} - \text{MínimoEscala}} \times 100$$
- **Cores Padronizadas:**
  - Segmento Excelente: `#059669`
  - Segmento Bom: `#10B981`
  - Segmento Médio/Adequado: `#F59E0B`
  - Segmento Limítrofe/Risco: `#DC2626`

### 7.3 Anéis de Composição Corporal (Concentric Dual-Rings)
- Para o relatório executivo (1 página), anéis concêntricos inspirados no padrão Apple Fitness / Stride:
  - Anel Externo: % de Massa Magra em relação à meta (Verde `#00D09E`).
  - Anel Interno: % de Massa Adiposa em relação ao limite saudável (Neutro/Âmbar).

### 7.4 Badges & Selos Tipográficos Clean
- Badges sem o "AI Look":
  - Em vez de fundos coloridos translúcidos com ícones genéricos, usar caixas retangulares clássicas com cantos levemente arredondados (`border border-neutral-300 px-2 py-0.5 text-[7pt] font-bold text-neutral-800`).

---

## 8. Arquitetura de Integração & Geração de PDF

```
+-------------------------------------------------------------+
|                     FRONTEND (React)                        |
|  - Componente <LaudoA4Preview />                            |
|  - Estilos print-laudo.css carregados                        |
|  - Botão "Imprimir / Salvar PDF" via window.print()         |
+------------------------------+------------------------------+
                               |
                               | (Ou via Server-side Engine)
                               v
+-------------------------------------------------------------+
|                 BACKEND (PDF Render Engine)                 |
|  - Chromium Headless (Playwright / Puppeteer)               |
|  - Page.goto(laudoUrl, { waitUntil: 'networkidle0' })       |
|  - Page.pdf({                                               |
|      format: 'A4',                                          |
|      printBackground: true,                                 |
|      margin: { top: '12mm', bottom: '12mm',                 |
|                left: '14mm', right: '14mm' }                |
|    })                                                       |
|  - Stream do Buffer de PDF gerado para o cliente            |
+-------------------------------------------------------------+
```

### 8.1 Checklist de Verificação Pré-Deploy (Quality Assurance)
1. [ ] A página 1 não transborda 1 linha sequer para a página 2 em impressoras virtuais (Microsoft Print to PDF, Save as PDF do Chrome, CUPS do Linux).
2. [ ] Gráficos e réguas possuem contraste suficiente para leitura límpida se o documento for xerocado ou impresso em modo rascunho monocromático.
3. [ ] Todos os campos de texto do avaliador e do aluno possuem `text-overflow: ellipsis` ou quebra segura de palavra para evitar que nomes extensos quebrem o grid.
4. [ ] O QR Code de validação possui URL curta funcional com token seguro assinado para verificação de autenticidade pública.
5. [ ] O cabeçalho suporta branding customizado de qualquer academia ou personal trainer (Tenant isolado) sem desalinhar os blocos métricos.
