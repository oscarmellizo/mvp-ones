import 'package:dio/dio.dart';

const Map<String, String> secretSantaSpanishFallbacks = {
  'secret_santa.title': 'Amigo Secreto',
  'secret_santa.loading': 'Cargando Amigo Secreto...',
  'secret_santa.load_error': 'No se pudo cargar Amigo Secreto.',
  'secret_santa.retry': 'Reintentar',
  'secret_santa.conditions': 'Condiciones del intercambio',
  'secret_santa.minimum_budget': 'Mínimo sugerido',
  'secret_santa.currency': 'Moneda ISO',
  'secret_santa.delivery_date': 'Fecha (AAAA-MM-DD)',
  'secret_santa.delivery_time': 'Hora (HH:MM)',
  'secret_santa.date_label': 'Fecha',
  'secret_santa.time_label': 'Hora',
  'secret_santa.time_zone': 'Zona horaria (ej. America/Bogota)',
  'secret_santa.delivery_location': 'Lugar de entrega',
  'secret_santa.save_conditions': 'Guardar condiciones',
  'secret_santa.participants': 'Participantes',
  'secret_santa.selected_participants': 'Participantes seleccionados',
  'secret_santa.missing_email': 'Falta correo',
  'secret_santa.selected_missing_email':
      'Todos los participantes seleccionados deben tener correo.',
  'secret_santa.save_selection': 'Guardar selección',
  'secret_santa.selection_saved':
      'Selección guardada. No se enviaron invitaciones.',
  'secret_santa.draw': 'Sortear',
  'secret_santa.draw_confirmation_title': 'Realizar el sorteo',
  'secret_santa.draw_confirmation_two':
      'Con dos participantes, cada persona recibe a la otra. ¿Continuar?',
  'secret_santa.draw_confirmation_many':
      'Las asignaciones serán privadas y no se podrán cambiar sin cancelar. ¿Continuar?',
  'secret_santa.cancel': 'Volver',
  'secret_santa.cancel_title': 'Cancelar el sorteo',
  'secret_santa.cancel_confirmation':
      'Los resultados dejarán de estar disponibles y los participantes recibirán un aviso. Quien ya vio su resultado no podrá olvidarlo.',
  'secret_santa.cancelled': 'El sorteo fue cancelado.',
  'secret_santa.new_version': 'Nueva versión',
  'secret_santa.processing': 'El sorteo se está procesando de forma segura.',
  'secret_santa.draw_completed': 'Sorteo {version} completado.',
  'secret_santa.result_heading': 'Tu amigo secreto es',
  'secret_santa.result_privacy_note':
      'Este resultado es privado. Guárdalo en secreto hasta el intercambio.',
  'secret_santa.participants_load_error':
      'No pudimos cargar los participantes. Reintenta antes de editar la selección.',
  'secret_santa.refresh_error':
      'No pudimos actualizar el estado; volveremos a intentarlo.',
  'secret_santa.no_result': 'No hay sorteo disponible.',
  'secret_santa.retry_error':
      'No se pudo iniciar el sorteo. Revisa la selección y los correos.',
  'secret_santa.suggested_minimum_note':
      'El valor es un mínimo sugerido, no una compra obligatoria.',
  'secret_santa.members_left_notice':
      '{count} participante(s) dejaron el evento; sus resultados ya no son accesibles.',
};

String secretSantaDrawErrorMessage(Object error) {
  final serverMessage = switch (error) {
    DioException(:final response) => _responseMessage(response?.data),
    _ => '',
  };
  final message = serverMessage.toLowerCase();

  if (message.contains('accessdenied') ||
      message.contains('access denied') ||
      message.contains('not authorized to perform')) {
    return 'El servidor no tiene permiso para guardar esta selección. Contacta al equipo de Ones; no cambies los participantes.';
  }
  if (message.contains('email delivery must be configured')) {
    return 'El envío de correos no está configurado. El sorteo puede guardarse, pero las notificaciones requieren configuración de Ones.';
  }
  if (message.contains('email address')) {
    return secretSantaSpanishFallbacks['secret_santa.selected_missing_email']!;
  }
  if (message.contains('at least two selected')) {
    return 'Selecciona y guarda al menos dos participantes antes de sortear.';
  }
  if (message.contains('membership') ||
      message.contains('accepted event member') ||
      message.contains('current event member')) {
    return 'La membresía del evento cambió. Actualiza y guarda la selección.';
  }
  if (message.contains('exchange conditions')) {
    return 'Completa y guarda todas las condiciones antes de sortear.';
  }
  if (message.contains('game is locked') ||
      message.contains('game changed while')) {
    return 'El estado del sorteo cambió. Actualiza la pantalla e inténtalo de nuevo.';
  }

  return 'No se pudo iniciar el sorteo. Revisa las condiciones y los participantes seleccionados.';
}

String secretSantaSelectionErrorMessage(Object error) {
  final serverMessage = switch (error) {
    DioException(:final response) => _responseMessage(response?.data),
    _ => '',
  };
  final message = serverMessage.toLowerCase();

  if (message.contains('accessdenied') ||
      message.contains('access denied') ||
      message.contains('not authorized to perform')) {
    return 'El servidor no tiene permiso para guardar esta selección. Contacta al equipo de Ones; no cambies los participantes.';
  }
  if (message.contains('current event member') ||
      message.contains('membership')) {
    return 'La lista cambió. Actualiza el evento y selecciona solo miembros actuales.';
  }
  if (message.contains('game changed') || message.contains('game is locked')) {
    return 'El sorteo cambió de estado. Actualiza la pantalla antes de guardar otra vez.';
  }
  return 'No se pudo guardar la selección. Tus cambios siguen en pantalla; vuelve a intentarlo.';
}

String _responseMessage(Object? data) {
  if (data is Map) {
    final message = data['message'];
    return message is String ? message : '';
  }
  return '';
}
