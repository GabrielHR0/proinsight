// seed-laudo-data.js
// Popula o MongoDB proinsight_dev com usuários atualizados, academias/tenants,
// protocolos, clientes e avaliações históricas completas para a Folha de Laudo A4.

const dbName = (process.env.SEED_DB || 'proinsight_dev');
const db = db.getSiblingDB(dbName);

print('--- INICIANDO POPULAÇÃO DE DADOS PARA LAUDO A4 ---');

// 1. Identificar Usuários Existentes
const adminUser = db.users.findOne({ userName: 'admin' });
const betaUser = db.users.findOne({ userName: 'Beta' });

if (!adminUser || !betaUser) {
  print('ERRO: Usuários admin e/ou Beta não encontrados!');
}

const adminId = adminUser._id.toString();
const betaId = betaUser._id.toString();
const personalTenantId = '6b00469289ade381cd6afce1';
const padraoTenantId = 'academia_padrao';

print('Admin ID:', adminId);
print('Beta ID:', betaId);

// 2. Atualizar Usuários para garantir CREF e Acesso aos Tenants
db.users.updateOne(
  { _id: adminUser._id },
  {
    $set: {
      cref: '019284-G/SP',
      tenantIds: [padraoTenantId, personalTenantId],
      academiaRoles: {
        [padraoTenantId]: ['super_admin_role', 'role_admin'],
        [personalTenantId]: ['super_admin_role', 'role_admin']
      },
      updatedAt: new Date()
    }
  }
);

db.users.updateOne(
  { _id: betaUser._id },
  {
    $set: {
      cref: '012345-G/SP',
      tenantIds: [personalTenantId, padraoTenantId],
      academiaRoles: {
        [personalTenantId]: ['role_admin'],
        [padraoTenantId]: ['role_admin']
      },
      updatedAt: new Date()
    }
  }
);
print('✓ Usuários atualizados com CREF e papéis em ambos os tenants.');

// 3. Garantir Tenants
db.tenants.updateOne(
  { _id: ObjectId(personalTenantId) },
  {
    $addToSet: { members: adminId }
  }
);

db.tenants.updateOne(
  { _id: padraoTenantId },
  {
    $set: {
      type: 'ACADEMIA',
      name: 'Centro de Treinamento Performance',
      slug: 'ct-performance',
      ownerId: adminId,
      active: true,
      branding: {
        primaryColor: '#00D09E'
      },
      contact: {
        email: 'contato@ctperformance.com.br',
        phone: '(11) 98765-4321'
      },
      settings: {
        allowStaffSharing: true,
        allowStaffCreateProtocols: true
      },
      members: [adminId, betaId],
      tenantEntitlements: [],
      usageCounters: {},
      updatedAt: new Date(),
      _class: 'com.prosup.proinsight.infrastructure.persistence.document.TenantDocument'
    },
    $setOnInsert: {
      createdAt: new Date()
    }
  },
  { upsert: true }
);
print('✓ Tenants configurados com sucesso.');

// 4. Garantir Coleção academias (para compatibilidade legada)
db.academias.updateOne(
  { _id: personalTenantId },
  {
    $set: {
      ownerId: betaId,
      nomeFantasia: 'Personal - Beta',
      razaoSocial: 'Personal - Beta Treinamento Personalizado LTDA',
      telefone: '(11) 98765-4321',
      endereco: {
        rua: 'Av. Paulista',
        numero: '1000',
        cidade: 'São Paulo',
        estado: 'SP',
        cep: '01310-100'
      },
      updatedAt: new Date(),
      _class: 'com.prosup.proinsight.infrastructure.persistence.document.AcademiaDocument'
    },
    $setOnInsert: { createdAt: new Date() }
  },
  { upsert: true }
);

db.academias.updateOne(
  { _id: padraoTenantId },
  {
    $set: {
      ownerId: adminId,
      nomeFantasia: 'Centro de Treinamento Performance',
      razaoSocial: 'Centro de Treinamento Performance LTDA',
      telefone: '(11) 98765-4321',
      endereco: {
        rua: 'Av. Faria Lima',
        numero: '2500',
        cidade: 'São Paulo',
        estado: 'SP',
        cep: '01452-000'
      },
      updatedAt: new Date(),
      _class: 'com.prosup.proinsight.infrastructure.persistence.document.AcademiaDocument'
    },
    $setOnInsert: { createdAt: new Date() }
  },
  { upsert: true }
);
print('✓ Coleção academias sincronizada.');

// 5. Garantir Protocolos no ProtocoloHub
db.protocolos.updateOne(
  { _id: 'protocolo_bioimpedancia' },
  {
    $set: {
      nome: 'Bioimpedância Tetrapolar',
      categoria: 'COMPOSICAO_CORPORAL',
      padrao: true,
      strategyKey: 'BIOIMPEDANCIA',
      descricao: 'Avaliação da composição corporal por bioimpedância elétrica multifrequencial.',
      unidadeMedida: '% gordura / kg',
      equipamentoNecessario: 'Balança de Bioimpedância Tetrapolar',
      updatedAt: new Date(),
      _class: 'com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument'
    },
    $setOnInsert: { createdAt: new Date() }
  },
  { upsert: true }
);

db.protocolos.updateOne(
  { _id: 'protocolo_pollock_7dobras' },
  {
    $set: {
      nome: 'Pollock 7 Dobras / Jackson & Pollock',
      categoria: 'COMPOSICAO_CORPORAL',
      padrao: true,
      strategyKey: 'POLLOCK_7',
      descricao: 'Protocolo de Jackson & Pollock 7 dobras com equação de Siri para cálculo da densidade e gordura corporal.',
      unidadeMedida: '% gordura / mm',
      equipamentoNecessario: 'Plicômetro Científico (Cescorf/Harpenden), Fita Antropométrica',
      updatedAt: new Date(),
      _class: 'com.prosup.proinsight.infrastructure.persistence.document.ProtocoloAvaliacaoDocument'
    },
    $setOnInsert: { createdAt: new Date() }
  },
  { upsert: true }
);
print('✓ Protocolos de Composição Corporal registrados.');

// 6. Limpar e Inserir Clientes e Avaliações para ambos os Tenants
// Remove clientes de teste anteriores se existirem
db.clientes.deleteMany({ email: { $in: [
  'rodrigo.mendes@email.com',
  'mariana.alcantara@email.com',
  'carlos.antunes@email.com',
  'rodrigo.mendes.padrao@email.com',
  'mariana.alcantara.padrao@email.com',
  'carlos.antunes.padrao@email.com'
] } });

const targetTenants = [
  { academiaId: personalTenantId, avaliadorId: betaId, suffix: '' },
  { academiaId: padraoTenantId, avaliadorId: adminId, suffix: '.padrao' }
];

for (const tenantCfg of targetTenants) {
  const { academiaId, avaliadorId, suffix } = tenantCfg;

  // --- CLIENTE 1: Rodrigo Mendes de Souza (Hero do Laudo A4) ---
  const cliente1Doc = {
    fullName: 'Rodrigo Mendes de Souza',
    email: 'rodrigo.mendes' + (suffix ? suffix : '') + '@email.com',
    phone: '(11) 99887-6655',
    cpf: suffix ? '342.871.908-16' : '342.871.908-15',
    dataNascimento: new Date('1998-03-14T00:00:00Z'),
    sexo: 'MASCULINO',
    endereco: {
      rua: 'Rua Oscar Freire',
      numero: '1420',
      cidade: 'São Paulo',
      estado: 'SP',
      cep: '01426-001'
    },
    academiaId: academiaId,
    avaliadorId: avaliadorId,
    active: true,
    createdAt: new Date('2026-05-15T09:00:00Z'),
    updatedAt: new Date('2026-11-20T10:00:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument'
  };
  const cliente1Result = db.clientes.insertOne(cliente1Doc);
  const c1Id = cliente1Result.insertedId.toString();

  // Limpa avaliações antigas desse cliente se houver
  db.avaliacoesFisicas.deleteMany({ clienteId: c1Id });

  // AVALIAÇÃO 1 DE RODRIGO (20/05/2026 - Há 6 meses)
  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_bioimpedancia',
    medicoes: [{
      tipo: 'BIOIMPEDANCIA',
      pesoKg: 85.0,
      percentualGordura: 18.5,
      massaMagraKg: 69.2,
      massaGordaKg: 15.8,
      aguaCorporalPercentual: 58.2,
      gorduraVisceral: 6.0,
      tmbKcal: 1810.0,
      idadeMetabolica: 27,
      observacoes: 'Primeira avaliação física. Aluno com meta de hipertrofia e redução de adiposidade.',
      medidoEm: new Date('2026-05-20T10:00:00Z'),
      createdAt: new Date('2026-05-20T10:00:00Z'),
      updatedAt: new Date('2026-05-20T10:00:00Z'),
      _class: 'medicaoBioimpedancia'
    }],
    createdAt: new Date('2026-05-20T10:00:00Z'),
    updatedAt: new Date('2026-05-20T10:00:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_imc_oms',
    medicoes: [{
      tipo: 'IMC',
      massaCorporalGramas: 85000,
      alturaCm: 182,
      pesoKg: 85.0,
      imcCalculado: 25.66,
      classificacaoImc: 'SOBREPESO',
      observacoes: 'IMC no limite superior de sobrepeso leve.',
      medidoEm: new Date('2026-05-20T10:05:00Z'),
      createdAt: new Date('2026-05-20T10:05:00Z'),
      updatedAt: new Date('2026-05-20T10:05:00Z'),
      _class: 'medicaoImc'
    }],
    createdAt: new Date('2026-05-20T10:05:00Z'),
    updatedAt: new Date('2026-05-20T10:05:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_vo2max_cooper',
    medicoes: [{
      tipo: 'VO2_MAX',
      protocolo: 'COOPER',
      distanciaMetros: 2450,
      tempoSegundos: 720,
      frequenciaCardiacaBpm: 182,
      pesoKg: 85.0,
      vo2MaxCalculado: 43.48,
      metsCalculado: 12.42,
      classificacaoVo2: 'BOM',
      observacoes: 'Teste Cooper 12 min. Bom rendimento cardiorrespiratório inicial.',
      medidoEm: new Date('2026-05-20T10:30:00Z'),
      createdAt: new Date('2026-05-20T10:30:00Z'),
      updatedAt: new Date('2026-05-20T10:30:00Z'),
      _class: 'medicaoVo2Max'
    }],
    createdAt: new Date('2026-05-20T10:30:00Z'),
    updatedAt: new Date('2026-05-20T10:30:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  // AVALIAÇÃO 2 DE RODRIGO (20/08/2026 - Há 3 meses)
  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_bioimpedancia',
    medicoes: [{
      tipo: 'BIOIMPEDANCIA',
      pesoKg: 83.0,
      percentualGordura: 16.1,
      massaMagraKg: 69.6,
      massaGordaKg: 13.4,
      aguaCorporalPercentual: 60.1,
      gorduraVisceral: 5.0,
      tmbKcal: 1830.0,
      idadeMetabolica: 26,
      observacoes: 'Reavaliação 90 dias: perda de 2.4kg de gordura e ganho de 400g de massa magra.',
      medidoEm: new Date('2026-08-20T10:00:00Z'),
      createdAt: new Date('2026-08-20T10:00:00Z'),
      updatedAt: new Date('2026-08-20T10:00:00Z'),
      _class: 'medicaoBioimpedancia'
    }],
    createdAt: new Date('2026-08-20T10:00:00Z'),
    updatedAt: new Date('2026-08-20T10:00:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_imc_oms',
    medicoes: [{
      tipo: 'IMC',
      massaCorporalGramas: 83000,
      alturaCm: 182,
      pesoKg: 83.0,
      imcCalculado: 25.06,
      classificacaoImc: 'SOBREPESO',
      observacoes: 'IMC em transição para faixa normal.',
      medidoEm: new Date('2026-08-20T10:05:00Z'),
      createdAt: new Date('2026-08-20T10:05:00Z'),
      updatedAt: new Date('2026-08-20T10:05:00Z'),
      _class: 'medicaoImc'
    }],
    createdAt: new Date('2026-08-20T10:05:00Z'),
    updatedAt: new Date('2026-08-20T10:05:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_vo2max_cooper',
    medicoes: [{
      tipo: 'VO2_MAX',
      protocolo: 'COOPER',
      distanciaMetros: 2680,
      tempoSegundos: 720,
      frequenciaCardiacaBpm: 178,
      pesoKg: 83.0,
      vo2MaxCalculado: 48.62,
      metsCalculado: 13.89,
      classificacaoVo2: 'EXCELENTE',
      observacoes: 'Evolução notável de 230 metros no Cooper 12 min.',
      medidoEm: new Date('2026-08-20T10:30:00Z'),
      createdAt: new Date('2026-08-20T10:30:00Z'),
      updatedAt: new Date('2026-08-20T10:30:00Z'),
      _class: 'medicaoVo2Max'
    }],
    createdAt: new Date('2026-08-20T10:30:00Z'),
    updatedAt: new Date('2026-08-20T10:30:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  // AVALIAÇÃO 3 DE RODRIGO (20/11/2026 - Atual / Folha A4 Blueprint)
  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_pollock_7dobras',
    medicoes: [{
      tipo: 'BIOIMPEDANCIA',
      pesoKg: 81.4,
      percentualGordura: 14.2,
      massaMagraKg: 69.8,
      massaGordaKg: 11.6,
      aguaCorporalPercentual: 62.5,
      gorduraVisceral: 4.0,
      tmbKcal: 1850.0,
      idadeMetabolica: 24,
      observacoes: 'Excelente evolução nos últimos 90 dias, com perda de 4.2 kg de massa adiposa acumulada e manutenção integral da massa magra. Relação cintura-quadril em nível de baixíssimo risco coronariano.',
      medidoEm: new Date('2026-11-20T10:00:00Z'),
      createdAt: new Date('2026-11-20T10:00:00Z'),
      updatedAt: new Date('2026-11-20T10:00:00Z'),
      _class: 'medicaoBioimpedancia'
    }],
    createdAt: new Date('2026-11-20T10:00:00Z'),
    updatedAt: new Date('2026-11-20T10:00:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_imc_oms',
    medicoes: [{
      tipo: 'IMC',
      massaCorporalGramas: 81400,
      alturaCm: 182,
      pesoKg: 81.4,
      imcCalculado: 24.57,
      classificacaoImc: 'NORMAL',
      observacoes: 'IMC classificado como Eutrófico / Normal conforme OMS.',
      medidoEm: new Date('2026-11-20T10:05:00Z'),
      createdAt: new Date('2026-11-20T10:05:00Z'),
      updatedAt: new Date('2026-11-20T10:05:00Z'),
      _class: 'medicaoImc'
    }],
    createdAt: new Date('2026-11-20T10:05:00Z'),
    updatedAt: new Date('2026-11-20T10:05:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  db.avaliacoesFisicas.insertOne({
    clienteId: c1Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_vo2max_cooper',
    medicoes: [{
      tipo: 'VO2_MAX',
      protocolo: 'COOPER',
      distanciaMetros: 2850,
      tempoSegundos: 720,
      frequenciaCardiacaBpm: 174,
      pesoKg: 81.4,
      vo2MaxCalculado: 52.42,
      metsCalculado: 14.98,
      classificacaoVo2: 'EXCELENTE',
      frequenciasCardiacas: [
        { tempoDecorridoSegundos: 120, fcBpm: 135 },
        { tempoDecorridoSegundos: 240, fcBpm: 148 },
        { tempoDecorridoSegundos: 360, fcBpm: 159 },
        { tempoDecorridoSegundos: 480, fcBpm: 165 },
        { tempoDecorridoSegundos: 600, fcBpm: 170 },
        { tempoDecorridoSegundos: 720, fcBpm: 174 }
      ],
      observacoes: 'Distância percorrida excelente (2.850m). Nível aeróbico de atleta amador de alto rendimento.',
      medidoEm: new Date('2026-11-20T10:30:00Z'),
      createdAt: new Date('2026-11-20T10:30:00Z'),
      updatedAt: new Date('2026-11-20T10:30:00Z'),
      _class: 'medicaoVo2Max'
    }],
    createdAt: new Date('2026-11-20T10:30:00Z'),
    updatedAt: new Date('2026-11-20T10:30:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  // --- CLIENTE 2: Mariana Alcantara Silva (Perfil Feminino / Performance) ---
  const cliente2Doc = {
    fullName: 'Mariana Alcantara Silva',
    email: 'mariana.alcantara' + (suffix ? suffix : '') + '@email.com',
    phone: '(11) 98712-3344',
    cpf: suffix ? '419.502.834-23' : '419.502.834-22',
    dataNascimento: new Date('1995-07-22T00:00:00Z'),
    sexo: 'FEMININO',
    endereco: {
      rua: 'Alameda Santos',
      numero: '850',
      cidade: 'São Paulo',
      estado: 'SP',
      cep: '01418-100'
    },
    academiaId: academiaId,
    avaliadorId: avaliadorId,
    active: true,
    createdAt: new Date('2026-06-10T14:00:00Z'),
    updatedAt: new Date('2026-11-20T11:00:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument'
  };
  const cliente2Result = db.clientes.insertOne(cliente2Doc);
  const c2Id = cliente2Result.insertedId.toString();

  db.avaliacoesFisicas.insertOne({
    clienteId: c2Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_bioimpedancia',
    medicoes: [{
      tipo: 'BIOIMPEDANCIA',
      pesoKg: 64.0,
      percentualGordura: 24.5,
      massaMagraKg: 48.3,
      massaGordaKg: 15.7,
      aguaCorporalPercentual: 54.0,
      gorduraVisceral: 3.0,
      tmbKcal: 1410.0,
      idadeMetabolica: 29,
      observacoes: 'Avaliação inicial para programa de definição muscular e meia maratona.',
      medidoEm: new Date('2026-06-15T14:30:00Z'),
      createdAt: new Date('2026-06-15T14:30:00Z'),
      updatedAt: new Date('2026-06-15T14:30:00Z'),
      _class: 'medicaoBioimpedancia'
    }],
    createdAt: new Date('2026-06-15T14:30:00Z'),
    updatedAt: new Date('2026-06-15T14:30:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  db.avaliacoesFisicas.insertOne({
    clienteId: c2Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_bioimpedancia',
    medicoes: [{
      tipo: 'BIOIMPEDANCIA',
      pesoKg: 61.2,
      percentualGordura: 19.8,
      massaMagraKg: 49.1,
      massaGordaKg: 12.1,
      aguaCorporalPercentual: 57.2,
      gorduraVisceral: 2.0,
      tmbKcal: 1440.0,
      idadeMetabolica: 26,
      observacoes: 'Excelente resposta: redução de 4.7% de gordura corporal e ganho de 800g de massa magra.',
      medidoEm: new Date('2026-11-20T11:00:00Z'),
      createdAt: new Date('2026-11-20T11:00:00Z'),
      updatedAt: new Date('2026-11-20T11:00:00Z'),
      _class: 'medicaoBioimpedancia'
    }],
    createdAt: new Date('2026-11-20T11:00:00Z'),
    updatedAt: new Date('2026-11-20T11:00:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  // --- CLIENTE 3: Carlos Eduardo Antunes (Perfil Idoso / Fullerton Funcional) ---
  const cliente3Doc = {
    fullName: 'Carlos Eduardo Antunes',
    email: 'carlos.antunes' + (suffix ? suffix : '') + '@email.com',
    phone: '(11) 97123-4567',
    cpf: suffix ? '182.930.418-71' : '182.930.418-70',
    dataNascimento: new Date('1958-11-10T00:00:00Z'),
    sexo: 'MASCULINO',
    endereco: {
      rua: 'Rua Vergueiro',
      numero: '2100',
      cidade: 'São Paulo',
      estado: 'SP',
      cep: '04101-000'
    },
    academiaId: academiaId,
    avaliadorId: avaliadorId,
    active: true,
    createdAt: new Date('2026-08-01T09:00:00Z'),
    updatedAt: new Date('2026-11-20T09:30:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument'
  };
  const cliente3Result = db.clientes.insertOne(cliente3Doc);
  const c3Id = cliente3Result.insertedId.toString();

  db.avaliacoesFisicas.insertOne({
    clienteId: c3Id,
    avaliadorId: avaliadorId,
    academiaId: academiaId,
    protocoloId: 'protocolo_avaliacao_funcional_idoso',
    medicoes: [{
      tipo: 'FUNCIONAL',
      sentarLevantar30s: 16,
      flexaoCotovelo30s: 18,
      marchaEstacionaria2Min: 95,
      sentarAlcancarPes: 4.0,
      alcancarCostas: -1.0,
      levantarCaminhar25m: 4.8,
      percentis: {
        sentarLevantar: 75,
        flexaoCotovelo: 80,
        marchaEstacionaria: 70,
        sentarAlcancarPes: 85,
        alcancarCostas: 60,
        levantarCaminhar: 75
      },
      observacoes: 'Bateria de Fullerton concluída com excelência. Excelente autonomia motora e força funcional.',
      medidoEm: new Date('2026-11-20T09:30:00Z'),
      createdAt: new Date('2026-11-20T09:30:00Z'),
      updatedAt: new Date('2026-11-20T09:30:00Z'),
      _class: 'medicaoFuncional'
    }],
    createdAt: new Date('2026-11-20T09:30:00Z'),
    updatedAt: new Date('2026-11-20T09:30:00Z'),
    _class: 'com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument'
  });

  print('✓ Clientes e avaliações inseridos para tenant:', academiaId);
}

print('--- RESUMO FINAL DO BANCO ---');
print('Total Clientes:', db.clientes.countDocuments());
print('Total Avaliações:', db.avaliacoesFisicas.countDocuments());
print('Total Usuários:', db.users.countDocuments());
print('Total Tenants:', db.tenants.countDocuments());
print('Total Protocolos:', db.protocolos.countDocuments());
print('--- SUCESSO! ---');
